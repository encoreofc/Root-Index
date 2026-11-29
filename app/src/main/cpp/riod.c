/*
 * riod -- Root Index's own tiny root broker.
 *
 * Started once at boot, as root, by a Magisk service.d script (see RiodSetup.kt). By the time Magisk
 * runs service.d scripts it is already root, the same way any other boot script is -- riod itself
 * never asks Magisk's su-policy database for anything.
 *
 * From then on this process is the ONLY thing Root Index's own app talks to for its OWN root commands.
 * It does not manage root for any other app: the Superuser screen's allow/deny list for other apps is
 * unrelated and keeps using Magisk's own su mechanism (SuPolicies.kt) exactly as before.
 *
 * Who may use it: only the one registered "admin" app. The caller is identified by the kernel
 * (SO_PEERCRED on the socket), not by anything the caller says, so it cannot be spoofed. The admin is
 * stored as "<uid> <package>" in DATA_DIR/admin and is trusted only while /data/system/packages.list
 * still lists that package with that uid (so a different app that is handed the same uid after an
 * uninstall gets nothing). Anything unreadable or odd means "no admin": the daemon fails closed.
 *
 * Protocol, over an abstract AF_UNIX stream socket named ABSTRACT_NAME (no filesystem node, so there
 * is no file permission to manage). All numbers are little-endian.
 *
 *   client -> server: 1 byte version (must equal PROTO_VERSION), 1 byte request:
 *       REQ_PING: nothing else follows.
 *       REQ_RUN:  4-byte length N, then N bytes: a shell command (no embedded NUL, 1..MAX_COMMAND).
 *
 *   server -> client:
 *       REQ_PING: 1 byte ST_OK, then a 4-byte admin uid (0 if none is registered yet).
 *       REQ_RUN, caller is not the registered admin: 1 byte ST_DENIED, then the connection closes.
 *       REQ_RUN, allowed: 1 byte ST_OK, then the command's own stdout+stderr (merged), written as
 *           the child produces it, then one trailing 5-byte frame (0xFF followed by the exit code;
 *           256+signal if the command was killed by a signal) and the connection closes.
 *           A client should read everything until EOF and only then look at the last 5 bytes.
 *       Bad version, unknown request, bad length or a NUL in the command: 1 byte ST_PROTO.
 *       The command could not be started: 1 byte ST_FAIL.
 *     After any status byte other than ST_OK the client should stop reading: the connection is
 *     closed and a further read may report a reset instead of a clean end.
 *
 * If the client closes its end while a command runs, the command's whole process group is killed.
 * The command's stdin is /dev/null. Several clients can be served at the same time, each in its own
 * process; callers that are not the admin are limited to a few slots so they cannot starve it.
 *
 * Command line (all but "serve" are one-shot and exit):
 *     riod [serve [-f]]            run the daemon (in the background unless -f)
 *     riod set-admin <uid> <pkg>   register the admin app (run as root)
 *     riod clear-admin             forget the admin app
 *
 * The macros below can only be changed when compiling (the unit tests do that); nothing is read from
 * the environment or the command line, because this program runs as root.
 */
#define _GNU_SOURCE
#include <ctype.h>
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <poll.h>
#include <signal.h>
#include <stdarg.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <sys/un.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>

#ifndef ABSTRACT_NAME
#define ABSTRACT_NAME "rootindex.riod.v1"
#endif
#ifndef DATA_DIR
#define DATA_DIR "/data/adb/riod"
#endif
#ifndef PACKAGES_LIST
#define PACKAGES_LIST "/data/system/packages.list"
#endif
#ifndef SHELL_PATH
#define SHELL_PATH "/system/bin/sh"
#endif
#ifndef COMMAND_PATH
#define COMMAND_PATH "/system/bin:/system/xbin:/debug_ramdisk:/sbin:/data/adb/magisk"
#endif

#define PROTO_VERSION 1

#define REQ_PING 1
#define REQ_RUN 2

#define ST_DENIED 0x00
#define ST_OK 0x01
#define ST_PROTO 0x02
#define ST_FAIL 0x03

#define FRAME_EXIT 0xFF

/* Android app uids of the first (owner) user. System uids such as 1000 or 2000 can never be admin. */
#define APP_UID_MIN 10000u
#define APP_UID_MAX 19999u

#define MAX_COMMAND 120000u      /* one argv string may not exceed 128 KiB on Linux */
#define HEADER_TIMEOUT_MS 5000   /* time a client has to send its whole request */
#define MAX_CHILDREN 32          /* connections served at once */
#define MAX_UNTRUSTED 8          /* of those, how many may be callers that are not the admin */
#define LOG_LIMIT 65536          /* the log stops growing here */
#define LINGER_MS 300

_Static_assert(sizeof(ABSTRACT_NAME) < sizeof(((struct sockaddr_un *)0)->sun_path),
               "ABSTRACT_NAME is too long");

static int log_fd = STDERR_FILENO;

static void rlog(const char *fmt, ...) {
    off_t size = lseek(log_fd, 0, SEEK_END);
    if (size > LOG_LIMIT) return;
    char line[320];
    int n = snprintf(line, sizeof line, "riod[%d]: ", (int)getpid());
    if (n < 0) return;
    va_list ap;
    va_start(ap, fmt);
    int m = vsnprintf(line + n, sizeof line - (size_t)n - 1, fmt, ap);
    va_end(ap);
    if (m < 0) return;
    size_t len = (size_t)n + (size_t)m;
    if (len > sizeof line - 2) len = sizeof line - 2;
    line[len++] = '\n';
    ssize_t ignored = write(log_fd, line, len);
    (void)ignored;
}

static int64_t now_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (int64_t)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

static void put_le32(uint8_t *p, uint32_t v) {
    p[0] = (uint8_t)v;
    p[1] = (uint8_t)(v >> 8);
    p[2] = (uint8_t)(v >> 16);
    p[3] = (uint8_t)(v >> 24);
}

static uint32_t get_le32(const uint8_t *p) {
    return (uint32_t)p[0] | (uint32_t)p[1] << 8 | (uint32_t)p[2] << 16 | (uint32_t)p[3] << 24;
}

/* Reads exactly n bytes before the deadline (an now_ms() value). 0 on success, -1 otherwise. */
static int read_full(int fd, void *buf, size_t n, int64_t deadline) {
    uint8_t *p = buf;
    while (n > 0) {
        int64_t left = deadline - now_ms();
        if (left <= 0) return -1;
        struct pollfd pfd = {.fd = fd, .events = POLLIN};
        int r = poll(&pfd, 1, left > INT_MAX ? INT_MAX : (int)left);
        if (r < 0) {
            if (errno == EINTR) continue;
            return -1;
        }
        if (r == 0) return -1;
        ssize_t got = read(fd, p, n);
        if (got < 0) {
            if (errno == EINTR || errno == EAGAIN) continue;
            return -1;
        }
        if (got == 0) return -1;
        p += got;
        n -= (size_t)got;
    }
    return 0;
}

static int write_all(int fd, const void *buf, size_t n) {
    const uint8_t *p = buf;
    while (n > 0) {
        ssize_t sent = send(fd, p, n, MSG_NOSIGNAL);
        if (sent < 0) {
            if (errno == EINTR) continue;
            return -1;
        }
        p += sent;
        n -= (size_t)sent;
    }
    return 0;
}

/* Sends a one-byte answer and closes in a way that lets the client still read it. */
static void reply_and_close(int cfd, uint8_t status) {
    write_all(cfd, &status, 1);
    shutdown(cfd, SHUT_WR);
    int64_t deadline = now_ms() + LINGER_MS;
    uint8_t junk[512];
    for (;;) {
        int64_t left = deadline - now_ms();
        if (left <= 0) break;
        struct pollfd pfd = {.fd = cfd, .events = POLLIN};
        if (poll(&pfd, 1, (int)left) <= 0) break;
        if (read(cfd, junk, sizeof junk) <= 0) break;
    }
}

/* ---------------------------------------------------------------- admin registration */

static int valid_package_name(const char *s) {
    size_t len = strlen(s);
    if (len == 0 || len > 200) return 0;
    for (size_t i = 0; i < len; i++) {
        if (!isalnum((unsigned char)s[i]) && s[i] != '.' && s[i] != '_') return 0;
    }
    return 1;
}

/* True if packages.list has a line starting with exactly "<pkg> <uid>". */
static int package_has_uid(const char *pkg, unsigned long uid) {
    FILE *f = fopen(PACKAGES_LIST, "re");
    if (!f) return 0;
    char line[1024];
    int found = 0;
    while (!found && fgets(line, sizeof line, f)) {
        if (!strchr(line, '\n')) { /* a very long line: skip its tail so it is not read as a new line */
            int c;
            while ((c = fgetc(f)) != EOF && c != '\n') {}
        }
        char name[256];
        unsigned long u;
        if (sscanf(line, "%255s %lu", name, &u) == 2 && u == uid && strcmp(name, pkg) == 0) found = 1;
    }
    fclose(f);
    return found;
}

/* A file or folder we trust: ours, and not writable by anyone else. */
static int trusted_owner(const struct stat *st) {
    return st->st_uid == geteuid() && (st->st_mode & 022) == 0;
}

/* Reads the registered admin. 1 and *uid_out if there is a valid one, otherwise 0. */
static int load_admin(uid_t *uid_out) {
    struct stat dir;
    if (stat(DATA_DIR, &dir) < 0 || !S_ISDIR(dir.st_mode) || !trusted_owner(&dir)) return 0;
    int fd = open(DATA_DIR "/admin", O_RDONLY | O_CLOEXEC | O_NOFOLLOW);
    if (fd < 0) return 0;
    struct stat st;
    char buf[320];
    ssize_t n = -1;
    if (fstat(fd, &st) == 0 && S_ISREG(st.st_mode) && trusted_owner(&st)) n = read(fd, buf, sizeof buf - 1);
    close(fd);
    if (n <= 0) return 0;
    buf[n] = 0;
    unsigned long uid;
    char pkg[256];
    if (sscanf(buf, "%lu %255s", &uid, pkg) != 2) return 0;
    if (uid < APP_UID_MIN || uid > APP_UID_MAX || !valid_package_name(pkg)) return 0;
    if (!package_has_uid(pkg, uid)) return 0;
    *uid_out = (uid_t)uid;
    return 1;
}

static int authorized(uid_t caller) {
    uid_t admin;
    if (caller == 0) return 1; /* root needs nothing from us */
    return load_admin(&admin) && admin == caller;
}

static int ensure_data_dir(void) {
    if (mkdir(DATA_DIR, 0700) < 0 && errno != EEXIST) return -1;
    return chmod(DATA_DIR, 0700);
}

static int set_admin(const char *uid_text, const char *pkg) {
    char *end = NULL;
    errno = 0;
    unsigned long uid = strtoul(uid_text, &end, 10);
    if (errno || end == uid_text || *end || uid < APP_UID_MIN || uid > APP_UID_MAX) {
        fprintf(stderr, "riod: uid must be an app uid between %u and %u\n", APP_UID_MIN, APP_UID_MAX);
        return 1;
    }
    if (!valid_package_name(pkg)) {
        fprintf(stderr, "riod: invalid package name\n");
        return 1;
    }
    if (!package_has_uid(pkg, uid)) {
        fprintf(stderr, "riod: %s is not installed with uid %lu\n", pkg, uid);
        return 1;
    }
    if (ensure_data_dir() < 0) {
        fprintf(stderr, "riod: cannot prepare %s: %s\n", DATA_DIR, strerror(errno));
        return 1;
    }
    char text[320];
    int len = snprintf(text, sizeof text, "%lu %s\n", uid, pkg);
    int fd = open(DATA_DIR "/admin.tmp", O_WRONLY | O_CREAT | O_TRUNC | O_NOFOLLOW | O_CLOEXEC, 0600);
    if (fd < 0) {
        fprintf(stderr, "riod: cannot write the admin file: %s\n", strerror(errno));
        return 1;
    }
    int ok = write(fd, text, (size_t)len) == len && fsync(fd) == 0;
    ok = close(fd) == 0 && ok;
    if (!ok || rename(DATA_DIR "/admin.tmp", DATA_DIR "/admin") < 0) {
        unlink(DATA_DIR "/admin.tmp");
        fprintf(stderr, "riod: cannot save the admin file\n");
        return 1;
    }
    return 0;
}

static int clear_admin(void) {
    if (unlink(DATA_DIR "/admin") < 0 && errno != ENOENT) {
        fprintf(stderr, "riod: cannot remove the admin file: %s\n", strerror(errno));
        return 1;
    }
    return 0;
}

/* ---------------------------------------------------------------- one client */

static int peer_uid(int fd, uid_t *uid) {
    struct ucred cred;
    socklen_t len = sizeof cred;
    if (getsockopt(fd, SOL_SOCKET, SO_PEERCRED, &cred, &len) < 0) return -1;
    *uid = cred.uid;
    return 0;
}

/* Copies what is waiting in the pipe to the client. -1 if the client is gone. */
static int relay(int pipe_fd, int cfd, int *eof) {
    uint8_t buf[8192];
    for (;;) {
        ssize_t n = read(pipe_fd, buf, sizeof buf);
        if (n > 0) {
            if (write_all(cfd, buf, (size_t)n) < 0) return -1;
            continue;
        }
        if (n == 0) *eof = 1;
        if (n < 0 && errno == EINTR) continue;
        return 0; /* EOF, or nothing more right now (EAGAIN) */
    }
}

static void kill_group(pid_t pid) {
    kill(-pid, SIGKILL);
    kill(pid, SIGKILL);
    while (waitpid(pid, NULL, 0) < 0 && errno == EINTR) {}
}

static void run_command(int cfd, const char *cmd) {
    int fds[2];
    if (pipe2(fds, O_CLOEXEC) < 0) {
        reply_and_close(cfd, ST_FAIL);
        return;
    }
    pid_t pid = fork();
    if (pid < 0) {
        close(fds[0]);
        close(fds[1]);
        reply_and_close(cfd, ST_FAIL);
        return;
    }
    if (pid == 0) {
        setsid();
        int null = open("/dev/null", O_RDONLY | O_CLOEXEC);
        if (null < 0 || dup2(null, STDIN_FILENO) < 0 || dup2(fds[1], STDOUT_FILENO) < 0 ||
            dup2(fds[1], STDERR_FILENO) < 0)
            _exit(126);
        signal(SIGPIPE, SIG_DFL);
        signal(SIGCHLD, SIG_DFL);
        umask(022);
        if (chdir("/") < 0) _exit(126);
        setenv("PATH", COMMAND_PATH, 1);
        setenv("HOME", "/data/local/tmp", 1);
        execl(SHELL_PATH, "sh", "-c", cmd, (char *)NULL);
        _exit(127);
    }
    setpgid(pid, pid); /* also done by setsid() in the child; whichever runs first wins */
    close(fds[1]);
    fcntl(fds[0], F_SETFL, O_NONBLOCK);

    uint8_t ok = ST_OK;
    int alive = write_all(cfd, &ok, 1) == 0;
    int status = 0, exited = 0, eof = 0;
    while (alive && !exited) {
        struct pollfd pfd[2] = {
            {.fd = eof ? -1 : fds[0], .events = POLLIN}, /* a negative fd is skipped */
            {.fd = cfd, .events = 0},                    /* POLLHUP/POLLERR are always reported */
        };
        if (poll(pfd, 2, 200) < 0 && errno != EINTR) break;
        if (pfd[1].revents & (POLLHUP | POLLERR)) {
            alive = 0;
            break;
        }
        if (relay(fds[0], cfd, &eof) < 0) {
            alive = 0;
            break;
        }
        if (waitpid(pid, &status, WNOHANG) == pid) exited = 1;
    }
    if (!alive) {
        close(fds[0]);
        kill_group(pid);
        return;
    }
    /* The shell is gone. Take what it wrote last. Something it left running in the background may
     * still hold the pipe open, so do not wait for end-of-file. */
    if (relay(fds[0], cfd, &eof) < 0) {
        close(fds[0]);
        return;
    }
    close(fds[0]);
    uint8_t frame[5];
    frame[0] = FRAME_EXIT;
    put_le32(frame + 1, WIFEXITED(status) ? (uint32_t)WEXITSTATUS(status) : 256u + (uint32_t)WTERMSIG(status));
    write_all(cfd, frame, sizeof frame);
}

static void serve_request(int cfd, uid_t caller) {
    int64_t deadline = now_ms() + HEADER_TIMEOUT_MS;
    uint8_t head[2];
    if (read_full(cfd, head, sizeof head, deadline) < 0) return;
    if (head[0] != PROTO_VERSION) {
        reply_and_close(cfd, ST_PROTO);
        return;
    }
    if (head[1] == REQ_PING) {
        uid_t admin = 0;
        if (!load_admin(&admin)) admin = 0;
        uint8_t out[5] = {ST_OK};
        put_le32(out + 1, (uint32_t)admin);
        write_all(cfd, out, sizeof out);
        return;
    }
    if (head[1] != REQ_RUN) {
        reply_and_close(cfd, ST_PROTO);
        return;
    }
    if (!authorized(caller)) {
        rlog("denied uid %u", (unsigned)caller);
        reply_and_close(cfd, ST_DENIED);
        return;
    }
    uint8_t lenb[4];
    if (read_full(cfd, lenb, sizeof lenb, deadline) < 0) return;
    uint32_t n = get_le32(lenb);
    if (n == 0 || n > MAX_COMMAND) {
        reply_and_close(cfd, ST_PROTO);
        return;
    }
    char *cmd = malloc((size_t)n + 1);
    if (!cmd) {
        reply_and_close(cfd, ST_FAIL);
        return;
    }
    if (read_full(cfd, cmd, n, deadline) < 0) {
        free(cmd);
        return;
    }
    cmd[n] = 0;
    if (strlen(cmd) != n) {
        free(cmd);
        reply_and_close(cfd, ST_PROTO);
        return;
    }
    run_command(cfd, cmd);
    free(cmd);
}

/* ---------------------------------------------------------------- the daemon */

static struct {
    pid_t pid;
    int trusted;
} kids[MAX_CHILDREN];
static int kid_count;

static void reap(void) {
    int status;
    pid_t pid;
    while ((pid = waitpid(-1, &status, WNOHANG)) > 0) {
        for (int i = 0; i < kid_count; i++) {
            if (kids[i].pid == pid) {
                kids[i] = kids[--kid_count];
                break;
            }
        }
    }
}

static int untrusted_kids(void) {
    int n = 0;
    for (int i = 0; i < kid_count; i++) n += !kids[i].trusted;
    return n;
}

static int make_listener(void) {
    int fd = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    if (fd < 0) return -1;
    struct sockaddr_un addr;
    memset(&addr, 0, sizeof addr);
    addr.sun_family = AF_UNIX;
    size_t len = strlen(ABSTRACT_NAME);
    memcpy(addr.sun_path + 1, ABSTRACT_NAME, len); /* sun_path[0] == 0: an abstract name */
    socklen_t alen = (socklen_t)(offsetof(struct sockaddr_un, sun_path) + 1 + len);
    if (bind(fd, (struct sockaddr *)&addr, alen) < 0 || listen(fd, 64) < 0) {
        int saved = errno;
        close(fd);
        errno = saved;
        return -1;
    }
    return fd;
}

static void detach(void) {
    pid_t pid = fork();
    if (pid < 0) {
        perror("riod: fork");
        exit(1);
    }
    if (pid > 0) _exit(0);
    setsid();
    pid = fork();
    if (pid < 0) _exit(1);
    if (pid > 0) _exit(0);
    if (chdir("/") < 0) _exit(1);
    int null = open("/dev/null", O_RDWR);
    if (null >= 0) {
        dup2(null, STDIN_FILENO);
        dup2(null, STDOUT_FILENO);
        dup2(null, STDERR_FILENO);
        if (null > STDERR_FILENO) close(null);
    }
}

static int serve(int foreground) {
    int lfd = make_listener();
    if (lfd < 0) {
        if (errno == EADDRINUSE) {
            fprintf(stderr, "riod: already running\n");
            return 0;
        }
        fprintf(stderr, "riod: cannot listen: %s\n", strerror(errno));
        return 1;
    }
    signal(SIGPIPE, SIG_IGN);
    signal(SIGHUP, SIG_IGN);
    umask(077);
    if (!foreground) {
        if (ensure_data_dir() == 0) {
            int fd = open(DATA_DIR "/riod.log", O_WRONLY | O_CREAT | O_APPEND | O_TRUNC | O_CLOEXEC, 0600);
            if (fd >= 0) log_fd = fd;
        }
        detach();
    }
    rlog("started, uid %u", (unsigned)geteuid());

    for (;;) {
        reap();
        struct pollfd pfd = {.fd = lfd, .events = POLLIN};
        if (poll(&pfd, 1, 1000) <= 0) continue; /* timeout or a signal: go round and reap */
        int cfd = accept4(lfd, NULL, NULL, SOCK_CLOEXEC);
        if (cfd < 0) {
            if (errno == EMFILE || errno == ENFILE || errno == ENOMEM) usleep(100000);
            continue;
        }
        uid_t caller;
        if (peer_uid(cfd, &caller) < 0) {
            close(cfd);
            continue;
        }
        int trusted = authorized(caller);
        reap(); /* count only the handlers that are really still running */
        if (kid_count >= MAX_CHILDREN || (!trusted && untrusted_kids() >= MAX_UNTRUSTED)) {
            close(cfd); /* too busy: drop it without spending a process */
            continue;
        }
        pid_t pid = fork();
        if (pid < 0) {
            close(cfd);
            continue;
        }
        if (pid == 0) {
            close(lfd);
            signal(SIGCHLD, SIG_DFL);
            serve_request(cfd, caller);
            close(cfd);
            _exit(0);
        }
        close(cfd);
        kids[kid_count].pid = pid;
        kids[kid_count].trusted = trusted;
        kid_count++;
    }
}

int main(int argc, char **argv) {
    const char *cmd = argc > 1 ? argv[1] : "serve";
    if (strcmp(cmd, "serve") == 0 && argc <= 3) {
        int foreground = argc == 3;
        if (foreground && strcmp(argv[2], "-f") != 0) goto usage;
        return serve(foreground);
    }
    if (strcmp(cmd, "set-admin") == 0 && argc == 4) return set_admin(argv[2], argv[3]);
    if (strcmp(cmd, "clear-admin") == 0 && argc == 2) return clear_admin();
usage:
    fprintf(stderr, "usage: riod [serve [-f]] | set-admin <uid> <package> | clear-admin\n");
    return 2;
}

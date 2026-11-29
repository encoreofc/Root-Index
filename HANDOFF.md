# Root Index — custom-manager প্রজেক্টের হ্যান্ডঅফ নোট (Step 1 + Step 2)

নতুন Claude চ্যাটে কাজ চালানোর জন্য। এই ফাইল + পুরো প্রজেক্ট zip একসাথে দিলে context পাওয়া যাবে। Owner বাংলায় কথা বলে, টেকনিক্যালি intermediate — সহজ বাংলায়, ছোট ধাপে, বড় assumption ছাড়া। Owner Termux দিয়ে নিজে push করে (repo private, session-এ push access নেই)।

## প্রজেক্ট কী
Android app `com.rootindex.app` (GPL-3.0)। কাজ: ফোন root করা — cable দিয়ে অন্য ফোন থেকে (unlock + boot image patch + flash), অথবা same ফোনে "Local Root" (আগে থেকে temp root/KernelSU/Magisk থাকলে)।

## Owner-এর আসল চাওয়া
আলাদা Magisk Manager app নয়। **RootIndex নিজেই root manager** হবে। Owner বড় কিছু বানাতে চায়, সময় দিতে রাজি।

## যা verified (Magisk সোর্স/release notes পড়ে)
- daemon কাকে manager ধরবে তা native binary-তে compile-time-এ বেক করা: `APP_PACKAGE_NAME` (consts.rs) আর signing certificate (`TRUSTED_CERT`, build.py `config.prop`-এর keystore থেকে)। Magisk README: release build-এ certificate মিলে না এমন manager-কে daemon reject করে ও uninstall করে দেয়; নিজের key দিয়ে sign করতে `config.prop` ব্যবহার করতে বলা আছে।
- Magisk v25.0 release note: daemon তার manager app-কে "blanket root access" দেয়।
- **Magisk v31.1 (আমাদের পিন করা ভার্সন, ২৫ অক্টোবর ২০২৬): su request-এর interactive prompt সরানো হয়েছে।** app hiding/stub-ও সরানো। এখন app-কে আগে থেকে Superuser tab-এ allow করতে হয়। না করলে root নেই।
- policy থাকে `/data/adb/magisk.db`-এর `policies` টেবিলে: `uid, policy, until, logging, notification`। policy 2 = allow, 1 = deny। `magisk --sqlite "<SQL>"` (root হিসেবে) দিয়ে পড়া/লেখা যায়। আউটপুট: প্রতি লাইনে `col=val|col=val`।
- v30.7/v31.0-তে manager না পেলে daemon-এর `am start` অসীম loop-এর bug ছিল (issue #10130), master-এ ফিক্স (commit a11ef9a, ১৬-১৮ সেপ্টেম্বর ২০২৬)। v31.1 changelog-এ "fix daemon exec signal handling" আছে — সম্ভবত ফিক্সটা ঢুকেছে, **কিন্তু আমি নিশ্চিত যাচাই করিনি**।
- `build.py`-তে `ndk` আর `native <targets>` subcommand master-এ আছে (v31.1 tag-এ হুবহু যাচাই করা হয়নি)।

## করা হয়েছে
**Step 1:** `scripts/build-custom-magisk.sh` (Magisk v31.1 সোর্স ক্লোন → `APP_PACKAGE_NAME`=`com.rootindex.app` → owner-এর `app/debug.keystore` দিয়ে build → `jniLibs/` ও `assets/patch/`-এ কপি), `.github/workflows/build.yml`, `NOTICE.md`। **CI ফলাফল এখনো অজানা।**

**Step 2 (এই zip):** v31.1-এ prompt নেই বলে নকশা সহজ হয়েছে।
- `data/su/SuPolicies.kt` — `su -c "magisk --sqlite ..."` দিয়ে policy list/set/remove। SQL শুধু integer দিয়ে বানানো।
- `ui/SuperuserScreen.kt` — Settings → Superuser। app list, search, system app toggle, allow করার আগে confirm dialog, `Shell (adb)` সারি সবসময় আছে। root না থাকলে "Root is not available here" দেখায়।
- `MainViewModel.installManager()` এখন `assets/patch/manager.apk`-এর বদলে **নিজের APK** (`applicationInfo.sourceDir`) target ফোনে ইনস্টল করে, কারণ patched boot image ঠিক এই package+key-কেই manager মানে।
- Verify স্ক্রিনের লেখা বদলানো: "Settings → Superuser → Shell চালু করো"।
- Manifest-এ `QUERY_ALL_PACKAGES` (app list দেখাতে)।

## Step 2.1 — v31.1 সোর্স পড়ে পাওয়া দুটো bug ও ফিক্স (২৯ নভেম্বর ২০২৬)
এই অংশ নিচের পুরোনো "test হয়নি" তালিকার item 3-5-এর চেয়ে নতুন।

**Bug 1 (গুরুতর, ফিক্সড):** `package.rs` manager APK-র zip comment-এ `versionCode>=31100` চায়। সাধারণ Gradle APK-তে সেটা নেই, তাই release daemon RootIndex-কে **uninstall** করে দিত।
ফিক্স: `scripts/apk_trust.py` (build script daemon-এর cert ও version `build/magisk-trust/`-এ রাখে; workflow APK-তে comment বসিয়ে `apksigner` দিয়ে আবার sign করে, তারপর যাচাই করে)। শুধু CI-র APK চলবে; হাতে `gradle assembleDebug` করা APK ফোনে ব্যবহার করা যাবে না।

**Bug 2 (ফিক্সড):** নতুন patch করা ফোনে `su` থাকে শুধু `/debug_ramdisk` (বা `/sbin`)-এ, যা PATH-এ নেই। ফিক্স: `data/su/RootShell.kt`, `LocalRoot.kt`, `SuPolicies.kt`, `RootCheck.kt`।

**সোর্স থেকে যাচাই হলো:** v31.1-এ request prompt নেই; manager নীরবে allow পায়; manager-এ শুধু `content call ... notify` যায় (logging/notification চালু থাকলে), তাই এখন দুটোই 0; `am start` নেই; v2 signature পড়া হয়; `magisk --sqlite` আউটপুট format ও `policies` schema মেলে; `build.py`-র `ndk` ও `native` subcommand আছে।

## ❗ পরের বড় কাজ: Magisk environment setup (এখনো নেই)
`bootstages.rs`: `/data/adb/magisk/busybox` না থাকলে post-fs-data মাঝপথে থামে, তখন `su` system PATH-এ বসে না, module/zygisk চলে না। ফলে RootIndex আর `adb shell` (পুরো path দিয়ে) root পেলেও **অন্য root app `su` খুঁজে পাবে না**।
পরিকল্পনা: official-এর মতো busybox (`Setup.kt`-এর `BUSYBOX_DOWNLOAD_URL` + checksum) bundle করা, app থেকে `/data/adb/magisk/`-এ বসানো (busybox, util_functions.sh ইত্যাদি), তারপর reboot।

## পরীক্ষার অবস্থা
- `apk_trust.py`: apksig সোর্স দিয়ে sign করা test APK এবং `package.rs`-এর `read_certificate` (হুবহু কপি) দিয়ে পাস।
- `RootShell`, `SuPolicies`, `LocalRoot`, `RootCheck`: kotlinc 2.0.21 + নকল `su` দিয়ে পাস।
- CI run #25: native Rust/C++ build সফল; `init-ld`-এর ফাইলনাম (`libinit-ld.so`) ভুল থাকায় কপি ধাপে থেমেছিল, ফিক্সড।
- **হয়নি:** পুরো app compile, APK sign ধাপ (CI-তে), আসল ফোন।

## ❗ এখনো test হয়নি (এই sandbox-এ kotlinc/ইন্টারনেট ছিল না)
1. Step 1 + Step 2 কোনোটাই compile/CI-তে চলেনি। প্রথমে CI চালিয়ে error থাকলে ঠিক করতে হবে।
2. কোনো আসল ফোনে চলেনি। প্রথম test: সাথে রাখা spare ফোনে (Tecno/Infinix/Pixel), যেটা হারালে ক্ষতি নেই।
3. unverified অনুমান: manager হিসেবে RootIndex-এর `su -c` সত্যিই prompt ছাড়া চলবে; `magisk` কমান্ড su shell-এর PATH-এ থাকবে; `magisk --sqlite` exit code ০ দেবে।
4. v31.1-এ daemon এখনো provider/`am start` দিয়ে manager-কে log/notify পাঠায় কিনা অজানা। RootIndex-এ এখন কোনো exported provider/activity নেই। ফোনে su চালালে logcat-এ `am start` retry দেখলে এটা ঠিক করতে হবে (provider: `content://com.rootindex.app.provider`)।
5. Magisk master-এ অক্টোবর ২০২৬-এ "full check apk sig block" commit আছে (v31.1-এর পরে)। v31.1 tag-এ আমাদের APK-র signature check পাস করবে কিনা (v1/v2/v3) আসল ফোনে দেখতে হবে।

## ⚠️ সতর্কতা
- Owner-এর Oppo ফোন ইচ্ছাকৃতভাবে root করা হবে না (locked bootloader, bootloop ঝুঁকি)। flash করার আগে সবসময় ঝুঁকি স্পষ্ট বলা।
- পরীক্ষা ছাড়া কোনো দরকারি ফোনে flash নয়।

## পরের চ্যাটে যা করবে
1. zip দেখে current state বোঝা।
2. Owner-কে জিজ্ঞেস: CI সফল? build log/error থাকলে ঠিক করা।
3. সফল হলে spare ফোনে test plan: cable flow → reboot → target-এ RootIndex ইনস্টল → Settings → Superuser → Shell on → Verify।
4. সমস্যা হলে `logcat` দেখে (item 3-4 উপরে) ঠিক করা।

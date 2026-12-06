# HermesSU — custom-manager প্রজেক্টের হ্যান্ডঅফ নোট (Step 1 + Step 2)

নতুন Claude চ্যাটে কাজ চালানোর জন্য। এই ফাইল + পুরো প্রজেক্ট zip একসাথে দিলে context পাওয়া যাবে। Owner বাংলায় কথা বলে, টেকনিক্যালি intermediate — সহজ বাংলায়, ছোট ধাপে, বড় assumption ছাড়া। Owner Termux দিয়ে নিজে push করে (repo private, session-এ push access নেই)।

## বর্তমান অবস্থা (১ ডিসেম্বর ২০২৬) — আগে এটা পড়ো
- **Owner নিশ্চিত করেছে:** GitHub Actions-এর সব run সবুজ, সর্বশেষ APK নামানো আছে। তাই নিচের পুরোনো ধাপগুলোতে লেখা "compile হয়নি / CI-তে প্রথম compile" এখন **পুরোনো তথ্য**: কোড compile হয়। (এই sandbox-এ এখনো kotlinc/gradle নেই, তাই Claude নিজে compile করে দেখতে পারে না; যাচাই CI-র।)
- **এখনো বাকি:** আসল ফোনে পুরো flow (unlock → patch → flash → verify) চালানো। Owner শিগগিরই spare ফোনে করবে। ফোন test না হওয়া পর্যন্ত নতুন ফিচার নয়, শুধু কোড পরিণত করা।
- **Owner-এর সিদ্ধান্ত:** আপাতত "add" নয়, "পরিণত" (refactor/মান বাড়ানো)। নিয়ম: **কোড শুধু সরবে, আচরণ বদলাবে না**, কারণ ফোনে test করার উপায় এখন নেই।

## Step 17 — পরিণত করার প্রথম ধাপ (১ ডিসেম্বর ২০২৬)
**kotlinc/gradle ছিল না: Kotlin কিছুই compile বা চালানো হয়নি। CI (Build APK + নতুন Unit tests) প্রথম যাচাই।**
- **মরা Console কোড মোছা:** `MainViewModel`-এর `runConsole`, `runFastbootCommand`, `runAdbCommand`, `adbResult`, `finished`, `ConsoleState`, `console` ভেরিয়েবল আর `data/console/ConsoleCommand.kt` সরানো হয়েছে। `console.running != null` শর্তগুলো সবসময় false ছিল (কেউ `console` বদলাত না), তাই আচরণ একই। **`consoleBlocked()` রাখা হয়েছে**, কারণ Terminal (`terminalFastboot`/`terminalAdb`) আর `installManager` এটা ব্যবহার করে। একটা লেখা বদলেছে: "The Console log has…" → "Type log in Terminal to see the phone's reply."
- **state ক্লাস আলাদা ফাইলে:** `MainViewModel.kt`-এর শুরুর enum/data class (ConnectStatus থেকে RestoreState পর্যন্ত ২৬টা) হুবহু `UiModels.kt`-এ সরানো হয়েছে (একই package, তাই কোথাও নতুন import লাগে না)। `MainViewModel.kt` ১৮৩৯ → ১৪৯৭ লাইন। `UiModels.kt`-এ VM-এর সব import কপি করা, কিছু অব্যবহৃত থাকতে পারে (শুধু warning, build ফেল নয়)।
- **Unit test (ফোন লাগে না):** `app/src/test/...` — `VbmetaImageTest` (flags bit, বাকি বাইট অপরিবর্তিত, hash, প্রত্যাখ্যান), `TerminalRulesTest` (`FastbootLine`, `Danger`), `SuPoliciesParseTest`, `BootImageCheckTest` (header v2/v4, Android/patch level, boot বনাম init_boot, partition সাইজ)। `app/build.gradle.kts`-এ `testImplementation("junit:junit:4.13.2")`।
- **CI:** নতুন আলাদা workflow `.github/workflows/tests.yml` (`gradle :app:testDebugUnitTest`)। ইচ্ছা করে `build.yml`-এর বাইরে: test লাল হলেও APK/release আটকায় না।
- **যাচাই যা হয়েছে:** test-এর আশা Python-এ নকল করে মেলানো হয়েছে (Danger regex, os_version/patch level বিট হিসাব)। **Kotlin test নিজে একবারও চলেনি।** প্রথম `Unit tests` run লাল হলে আগে test-এর ভুল সন্দেহ করো (কোডের নয়): artifact `unit-test-report` দেখো।
- **পরের ধাপ (ক্রম):** (১) Unit tests সবুজ করা। (২) বাকি `MainViewModel` ভাঙা, একবারে এক flow (Unlock → Patch/Flash → Local root/Restore), প্রতিটার পর CI। (৩) চেপে যাওয়া `catch` (প্রায় ২৪টা জায়গা) `DebugLog`-এ লেখা। (৪) চারটা `SharedPreferences` এক Settings ক্লাসে। (৫) সব `Text("...")` `strings.xml`-এ, তারপর বাংলা। (৬) `ktlint`/`detekt`।

## Step 18 — MainViewModel ভাঙা, পর্ব ১: `OnDeviceRoot` (১ ডিসেম্বর ২০২৬)
**kotlinc/gradle ছিল না: compile হয়নি, CI-তে প্রথম যাচাই। Step 17 (commit 1564bf5)-এর CI ফল আগে দেখে নিতে হবে।**
- cable ছাড়া দুটো flow ("On-device root" = Local root, আর "Restore stock") `MainViewModel.kt` থেকে নতুন `OnDeviceRoot.kt`-এ হুবহু সরানো হয়েছে। শুধু যান্ত্রিক বদল: `viewModelScope` → `scope`, `getApplication<Application>()` → `app` (যাচাই করা: সরানো অংশ আগের অংশের সাথে এই দুই বদল ছাড়া একই)।
- `MainViewModel`-এ এখন `val onDevice = OnDeviceRoot(app, viewModelScope)`। `local`/`restore` state এখন `vm.onDevice.local` / `vm.onDevice.restore`। `busyProbe`-এর শেষে `else -> onDevice.busyReason` (আগের মতোই "rooting this phone" / "restoring the stock image")।
- `ui/LocalRootScreen.kt` ও `ui/RestoreScreen.kt`-এ শুধু `vm.xxx` → `vm.onDevice.xxx`। আর কোনো স্ক্রিন এই state ছোঁয়নি (grep করা)।
- `OnDeviceRoot`-এর নিজের `BootPatcher(app)` আছে (BootPatcher-এ instance state নেই, তাই cable-এর patcher-এর সাথে ধাক্কা নেই)।
- `MainViewModel.kt` ১৪৯৭ → প্রায় ১০০০ লাইন।
- **পরের ধাপ:** Terminal-এর `terminalFastboot`/`terminalAdb` আর cable flow (Unlock/BootImage/Patch/Flash/vbmeta/BootOnce/Verify) আরও ছোট ভাগে; তারপর চেপে যাওয়া `catch`।

## Step 21–22 — সার্ভার: Check this phone + boot ফাইল শেয়ার (২ ডিসেম্বর ২০২৬)
**kotlinc/gradle ছিল না: Kotlin compile হয়নি, CI-তে প্রথম যাচাই।** Worker (`hermessu`, Turso + R2) ডেপলয় করা ও টেস্ট করা; অ্যাপ শুধু তার সাথে কথা বলে, Turso-তে সরাসরি নয়।
- **Step 21 (Check this phone):** `data/server/{ServerProtocol,ApiClient,MatchResult,ServerCheck}.kt`, `ui/ServerCard.kt`। Extract ট্যাবে "SERVER DATABASE" কার্ড; বোতাম চাপলে তবেই `/v1/match` যায় (শুধু fingerprint, vbmeta digest, brand, model)।
- **Step 22 (শেয়ার):** `UploadRules.kt` (Worker-এর allow-list-এর হুবহু কপি, pick, report JSON, উত্তর পড়া), `Contribute.kt` (পুরো ফ্লো), `ApiClient.putFile`, `ExtractViewModel.shareBootFiles()`, `ContributeCard` (Extract-এর ফলাফল পর্দায়, "Done"-এর ওপরে)।
- **নিয়ম:** শুধু Boot chain (boot, init_boot, vendor_boot, vendor_kernel_boot, recovery, dtbo, vbmeta*), শুধু চালু slot, শুধু `Outcome.OK` কপি। Identity/calibration/userdata কখনো না। vbmeta digest না থাকলে কিছুই যায় না।
- **আপলোডের আগে প্রতিটা ফাইলের গেট:** (১) `su cat` দিয়ে আবার পড়ে SHA-256 ও সাইজ এক্সট্রাক্টের রেকর্ডের সাথে মেলানো, (২) header magic, (৩) vbmeta-র flags (offset 120) 0 হতে হবে, (৪) boot/init_boot/recovery-তে `BootState.classify` STOCK হতে হবে (PATCHED বা UNKNOWN হলে পাঠায় না)। তারপর gzip, `POST /v1/report`, সার্ভার `upload` বললে `PUT`।
- **কেন `su cat`:** root-এর লেখা ফাইল অ্যাপ সরাসরি পড়তে পারবে কিনা নিশ্চিত নয়। কাজের কপি অ্যাপের private cache-এ, শেষে মোছা হয়।
- **অযাচাইকৃত:** (১) ফ্রি Workers প্ল্যানের CPU সীমায় বড় ইমেজ (৬৪ MB+) আটকাতে পারে; তখন `http_5xx` আসবে, কার্ড সেটা লিখে দেখায়। (২) `libbootimg.so` (magiskboot) দিয়ে stock-চেক আসল ফোনে চলেনি। (৩) পুরো Kotlin compile।
- **ডাটাবেসে টেস্ট রেকর্ড:** `TestPhone` নামের একটা build আছে, আসল পরীক্ষা শেষে মুছতে হবে।

## Step 24 — সরাসরি লাইভ শেয়ার (পার্টিশন থেকে, কিছু সেভ না করে) (২ ডিসেম্বর ২০২৬)
**kotlinc/gradle ছিল না: compile হয়নি, CI-তে প্রথম যাচাই।** Worker বদলায়নি।
- Extract-এর picker-এ (সার্ভার কার্ডের নিচে) "Share from this phone" কার্ড। চালু slot-এর Boot chain পার্টিশন `su cat` দিয়ে সরাসরি অ্যাপের private cache-এ পড়ে, গেট পার করে, আপলোড করে; Download ফোল্ডারে কিছু লেখা হয় না, শেষে cache মোছা হয়। নতুন কোড: `UploadRules.pickLive`, `Contribute.runLive`, `ExtractViewModel.shareLive/clearShare/liveShareableCount`, `ContributeCard(live=true, onClose=...)`।
- গেট আগের মতোই (হুবহু একই `checkAndPack`): header magic, vbmeta flags 0, boot/init_boot/recovery-তে STOCK, সাইজ। বাড়তি: পাথ `/dev/block/` দিয়ে শুরু না হলে বা `..` থাকলে পড়েই না; পড়া বাইট সংখ্যা পার্টিশন-টেবিলের সাইজের সাথে হুবহু না মিললে পাঠায় না।
- `Contribute.run` ভেঙে `identityProblem`, `send`, `checkAndPack` আলাদা হয়েছে (আচরণ একই)। `AppBusy`-তে শেয়ার চলার সময় "sharing boot files" দেখায়, তাই আপলোডের মাঝে update ইনস্টল হয় না।
- Temp root: কোনো আলাদা কোড নেই। অ্যাপ শুধু `su -c` চালায়, তাই KernelSU/Magisk/APatch বা অন্য যেকোনো অ্যাপ su দিলেই চলে। **অযাচাইকৃত:** temp root-এ su-র SELinux context ব্লক ডিভাইস পড়তে দেয় কিনা আসল ফোনে চলেনি; না দিলে কার্ডে "could not be read through su" আসবে।
- নতুন টেস্ট: `UploadRulesTest`-এ ৫টা (`livePick...`)।

## Step 25 — শুধু temp-root ফোন থেকে আপলোড + ফ্রি Workers প্ল্যানের জন্য Worker v2 (২ ডিসেম্বর ২০২৬)
**kotlinc/gradle ছিল না: compile হয়নি, CI-তে প্রথম যাচাই।**
- **Owner-এর নিয়ম:** ফাইল শুধু temp root ফোন থেকে (সেগুলোই আসল স্টক), পারমানেন্ট root ফোন থেকে কখনো না (boot বদলে গেছে)। root ছাড়া বা পারমানেন্ট root ফোনও ডাটাবেস দেখবে ও ডাউনলোড করবে। Cloudflare Paid প্ল্যান কেনা যাবে না, সব ফ্রি প্ল্যানে চলতে হবে।
- **`ShareGate.kt`:** বুটলোডার LOCKED আর `ro.boot.verifiedbootstate` = green হলেই শেয়ার। UNLOCKED/UNKNOWN/green নয় → কার্ডে কারণ লেখা, বোতাম নেই। `Contribute.run` ও `runLive` নিজেও আবার চেক করে। রিপোর্টের `identity`-তে `bootloader_locked: true`, `verified_boot: "green"` যায়; Worker এ দুটো ছাড়া `403 not_temp_root_source` দেয়। **সীমা:** ফোন নিজের সম্পর্কে এটা বলে, তাই এটা ফিল্টার, প্রমাণ নয়। পরের ধাপ হতে পারে Android Key Attestation (সার্ভারে সার্টিফিকেট চেইন যাচাই)।
- **Worker v2 (ফ্রি প্ল্যান: ১০ms CPU, রিকোয়েস্ট বডি ১০০ MB, মেমরি ১২৮ MB):** Worker আর আনজিপ বা হ্যাশ করে না। ফাইল গজিপ ছাড়া সরাসরি R2-তে যায় (`raw/xx/<sha>`), R2 নিজেই `put`-এর `sha256` অপশনে হ্যাশ মেলায়। এরপর প্রথম ১২৪ বাইট পড়ে header magic আর vbmeta flags (offset 120) দেখে; ব্যর্থ হলে ফাইল মুছে দেয়। সাইজ অবশ্যই ঘোষিত সাইজের সমান। স্টোরেজ ৯ GB-তে পৌঁছালে `507 storage_full` (R2 ফ্রি ১০ GB)। `MAX_RAW` = ১০০,০০০,০০০ বাইট; এর চেয়ে বড় পার্টিশন (যেমন ৯৬ MiB) এই প্ল্যানে নেওয়া যায় না।
- **গজিপ বাদ:** অ্যাপ এখন আসল ফাইল পাঠায় (`Contribute`) ও নামায় (`BlobDownload`)। ফল: আপলোড বড় (৬৪ MB পর্যন্ত), কিন্তু সার্ভারে সত্যিকারের হ্যাশ-যাচাই হয়।
- **ডাটাবেস মাইগ্রেশন:** Worker প্রথম চালুতে schema 1 → 2: পুরোনো `builds/blobs/build_images/reports` (শুধু `TestPhone` টেস্ট ডেটা) একবার মুছে যায়। install টোকেন থাকে।
- **নতুন টেস্ট:** `ShareGateTest`; `BlobDownloadTest` ও `UploadRulesTest` গজিপ ছাড়া।
- **অযাচাইকৃত:** R2 `put`-এ হ্যাশ না মিললে যে এরর মেসেজ আসে তার ভাষা (Worker `checksum|did not match|digest` দিয়ে ধরে; না মিললে `502 storage_error`)। আসল ফোনে আপলোড চালিয়ে দেখতে হবে।

## Step 23 — root ছাড়া ডাউনলোড (২ ডিসেম্বর ২০২৬)
**kotlinc/gradle ছিল না: compile হয়নি, CI-তে প্রথম যাচাই।**
- কারণ: root-ছাড়া ফোনে Extract ট্যাব শুধু "Root is not available here" দেখাত, সার্ভার কার্ড পিকারের ভেতরে থাকায় দেখা যেত না। এখন `NoRoot` ও `Failed` অবস্থাতেও `ServerCard` আসে।
- `data/server/BlobDownload.kt`: exact match-এর ফাইল `GET /v1/blob/<sha256>` (gzip) নামিয়ে অ্যাপ নিজে আনজিপ করে, প্রতি বাইট হ্যাশ করে; সাইজ ও SHA-256 ডাটাবেসের তালিকার সাথে হুবহু না মিললে সেভ করা ডকুমেন্ট মুছে দেয়। কোনো storage permission নেই: `ActivityResultContracts.CreateDocument` ("save as" ডায়ালগ) দিয়ে ব্যবহারকারী জায়গা বাছে, ফাইলের নাম `<part>.img`।
- কার্ডে শুধু exact build-এর ফাইলে Download বোতাম (same fingerprint বা অন্য build-এর ফাইল নামানো যায় না)। unverified ফাইলে সতর্কতা লেখা; conflict-এ "less common copy" লেবেল।
- ফ্ল্যাশ ধাপে `BootSource.DATABASE` যোগ করা এখনো বাকি (নামানো ফাইল এখন হাতে বেছে দিতে হয়)।
- `BlobDownloadTest`: আসল gzip দিয়ে ৮টা টেস্ট (ঠিক, upper-case hash, hash ভুল, ছোট, বড়, gzip নয়, কাটা, বর্ণনা)।

## Step 20 — Extract ট্যাব: পার্টিশন বের করা (২ ডিসেম্বর ২০২৬)
**kotlinc/gradle ছিল না: compile হয়নি, CI-তে প্রথম যাচাই।**
- নতুন ট্যাব `RootTab.EXTRACT` (Modules আর Terminal-এর মাঝে)। ট্যাব এখন ৬টা: `BottomNav` পর্দার প্রস্থ দেখে তিন মাপে (`NavFit`: ROOMY/SNUG/TIGHT) আঁটে, খোলা ট্যাবের লেখা দরকারে কাটা যায় (`weight(1f, fill = false)`)।
- `data/extract/PartitionCatalog.kt`: খাঁটি Kotlin। ৭টা গ্রুপ (Boot, Bootloader, Firmware, Identity, System, Other, Data), নাম দেখে গ্রুপ ঠিক করা, A/B স্লট, প্রিসেট, `formatSize`, `safeName`।
- `data/extract/PartitionExtractor.kt`: একটা `su` স্ক্রিপ্টে `/dev/block/by-name` ও `/dev/block/mapper` স্ক্যান (`P|B|নাম|সাইজ|পথ`); `dd` দিয়ে কপি, `sha256sum` দিয়ে হ্যাশ ও পার্টিশনের সাথে মেলানো; চলমান কাজের pid ফাইলে রাখা হয় যাতে স্টপ চাপলে `kill -9` দিয়ে থামানো যায় (`su` প্রসেস মারলে `dd` থামে না)। ফাইল root লেখে, তাই প্রোগ্রেস/হ্যাশ/ম্যানিফেস্ট সব root দিয়েই পড়া/লেখা হয়, শেষে `chmod 666`।
- আউটপুট: `/storage/emulated/0/Download/RootIndex/<মডেল>-<তারিখ-সময়>/` এ `<node>.img`, `SHA256SUMS`, `manifest.txt`।
- `ExtractViewModel.kt`: অ্যাক্টিভিটির সাথে বাঁচে (ট্যাব বদলালেও কপি চলে)। ট্যাব প্রথম খুললে তবেই তৈরি হয়, তাই অ্যাপ খুললেই `su` চায় না।
- `AppBusy` এখন একাধিক probe রাখে (`register`/`unregister` একই সই); কপি চলার সময় update ইনস্টল আটকায়।
- `userdata` কপি করলে ভেরিফাই প্রায় সবসময় MISMATCH আসে (চালু ফোনে ডেটা বদলায়), UI-তে সেটা লেখা আছে।
- নতুন আইকন: `Extract`/`ExtractOn`, `Signal`, `Warning`, `Folder`, `Stop`, `Expand`।
- **এখনো অজানা:** ফোনে আসল চালানো, `blockdev`/`stat`/`sha256sum` সব ROM-এ আছে কিনা, মাপে ছোট স্ক্রিনে ট্যাব বার। CI-র ফল আগে দেখতে হবে।

## Step 19.1 — CI লাল হয়েছিল, ঠিক করা হলো (১ ডিসেম্বর ২০২৬)
- **কী ভেঙেছিল:** Step 18-এ `OnDeviceRoot` সরানোর সময় `MainViewModel`-এর দুটো **private** জিনিস ছাড়া পড়েছিল: `MAX_PICKED_BYTES` (private companion-এ) আর `PickOutcome` (private nested class)। `compileReleaseKotlin` ১০টা error দেখায়, সবই `OnDeviceRoot.kt:412–446`-এ (Unresolved reference + তার থেকে type inference cascade)।
- **ফিক্স:** দুটোই `UiModels.kt`-এ `internal` top-level করা হয়েছে; `MainViewModel` থেকে মুছে ফেলা হয়েছে। দুই জায়গা একই জিনিস ব্যবহার করে।
- **শিক্ষা (পরের ভাগের জন্য নিয়ম):** কোড সরানোর আগে শুধু `grep` যথেষ্ট নয়: `private companion object` আর `private class`/`private fun`-ও খুঁজতে হবে। এখন সরানো ফাইলে VM-এর ঘোষণা করা নামের ব্যবহার যান্ত্রিকভাবে মেলানোর স্ক্রিপ্টে যাচাই করা হয় (import আর `.member` বাদ দিয়ে)। এই যাচাইয়ে `OnDeviceRoot.kt`/`TargetAdb.kt`-এ আর কোনো লুকানো নির্ভরতা মেলেনি।
- **এখনো অজানা:** Unit tests workflow-এর ফল। তিনটা build-log-ই `Build APK`-এর, সবগুলো এই একই error।

## Step 19 — MainViewModel ভাঙা, পর্ব ২: `TargetAdb` (১ ডিসেম্বর ২০২৬)
**kotlinc/gradle ছিল না: compile হয়নি, CI-তে প্রথম যাচাই। Step 17 ও 18-এর CI ফলও আগে দেখতে হবে।**
- boot হওয়া target ফোনের সাথে USB debugging-এর সব কাজ নতুন `TargetAdb.kt`-এ হুবহু সরানো হয়েছে: root check (`verifyRoot`, `runRootCheck`), HermesSU ইনস্টল (`installManager`, `runInstall`), শেয়ার করা `withAdb`, আর Terminal-এর `terminalAdb`। যান্ত্রিক বদল শুধু: `viewModelScope`→`scope`, `getApplication<Application>()`→`app`, `lastSerial`→`expectedSerial()`, `flash.phase == WORKING`→`flashing()`, `consoleBlocked()`→`commandsBlocked()` (যাচাই করা: সরানো অংশ আগেরটার সাথে এই বদল ছাড়া একই)।
- `MainViewModel` এখন পাতলা forward রাখে: `verify`, `manager` (getter), `verifyRoot()`, `installManager()`, `terminalAdb()`। **কোনো স্ক্রিন বদলায়নি** (`VerifyScreen`, `TerminalScreen` আগের মতো `vm.verify` ইত্যাদি ডাকে)।
- অন্য flow-এ `verify = VerifyState()` লেখা ৪ জায়গা আর `manager = ManagerState()` ১ জায়গা এখন `targetAdb.resetVerify()` / `resetManager()` (ঠিক একই কাজ)।
- `PRODUCT_NAME` regex VM-এর companion থেকে `TargetAdb`-এর companion-এ গেছে (VM-এ আর কোথাও লাগত না)।
- `MainViewModel.kt` এখন প্রায় ৮৪০ লাইন (শুরুতে ১৮৩৯)।
- **পরের ধাপ:** Terminal-এর fastboot দিক (`terminalFastboot`, `consoleBlocked`), তারপর cable flow (Unlock / BootImage / Patch / Flash / vbmeta / BootOnce) ছোট ভাগে; তারপর চেপে যাওয়া `catch`।

## প্রজেক্ট কী
Android app `com.hermessu.app` (GPL-3.0)। কাজ: ফোন root করা — cable দিয়ে অন্য ফোন থেকে (unlock + boot image patch + flash), অথবা same ফোনে "Local Root" (আগে থেকে temp root/KernelSU/Magisk থাকলে)।

## Owner-এর আসল চাওয়া
আলাদা Magisk Manager app নয়। **HermesSU নিজেই root manager** হবে। Owner বড় কিছু বানাতে চায়, সময় দিতে রাজি।

## যা verified (Magisk সোর্স/release notes পড়ে)
- daemon কাকে manager ধরবে তা native binary-তে compile-time-এ বেক করা: `APP_PACKAGE_NAME` (consts.rs) আর signing certificate (`TRUSTED_CERT`, build.py `config.prop`-এর keystore থেকে)। Magisk README: release build-এ certificate মিলে না এমন manager-কে daemon reject করে ও uninstall করে দেয়; নিজের key দিয়ে sign করতে `config.prop` ব্যবহার করতে বলা আছে।
- Magisk v25.0 release note: daemon তার manager app-কে "blanket root access" দেয়।
- **Magisk v31.1 (আমাদের পিন করা ভার্সন, ২৫ অক্টোবর ২০২৬): su request-এর interactive prompt সরানো হয়েছে।** app hiding/stub-ও সরানো। এখন app-কে আগে থেকে Superuser tab-এ allow করতে হয়। না করলে root নেই।
- policy থাকে `/data/adb/magisk.db`-এর `policies` টেবিলে: `uid, policy, until, logging, notification`। policy 2 = allow, 1 = deny। `magisk --sqlite "<SQL>"` (root হিসেবে) দিয়ে পড়া/লেখা যায়। আউটপুট: প্রতি লাইনে `col=val|col=val`।
- v30.7/v31.0-তে manager না পেলে daemon-এর `am start` অসীম loop-এর bug ছিল (issue #10130), master-এ ফিক্স (commit a11ef9a, ১৬-১৮ সেপ্টেম্বর ২০২৬)। v31.1 changelog-এ "fix daemon exec signal handling" আছে — সম্ভবত ফিক্সটা ঢুকেছে, **কিন্তু আমি নিশ্চিত যাচাই করিনি**।
- `build.py`-তে `ndk` আর `native <targets>` subcommand master-এ আছে (v31.1 tag-এ হুবহু যাচাই করা হয়নি)।

## করা হয়েছে
**Step 1:** `scripts/build-custom-magisk.sh` (Magisk v31.1 সোর্স ক্লোন → `APP_PACKAGE_NAME`=`com.hermessu.app` → owner-এর `app/debug.keystore` দিয়ে build → `jniLibs/` ও `assets/patch/`-এ কপি), `.github/workflows/build.yml`, `NOTICE.md`। **CI ফলাফল এখনো অজানা।**

**Step 2 (এই zip):** v31.1-এ prompt নেই বলে নকশা সহজ হয়েছে।
- `data/su/SuPolicies.kt` — `su -c "magisk --sqlite ..."` দিয়ে policy list/set/remove। SQL শুধু integer দিয়ে বানানো।
- `ui/SuperuserScreen.kt` — Settings → Superuser। app list, search, system app toggle, allow করার আগে confirm dialog, `Shell (adb)` সারি সবসময় আছে। root না থাকলে "Root is not available here" দেখায়।
- `MainViewModel.installManager()` এখন `assets/patch/manager.apk`-এর বদলে **নিজের APK** (`applicationInfo.sourceDir`) target ফোনে ইনস্টল করে, কারণ patched boot image ঠিক এই package+key-কেই manager মানে।
- Verify স্ক্রিনের লেখা বদলানো: "Settings → Superuser → Shell চালু করো"।
- Manifest-এ `QUERY_ALL_PACKAGES` (app list দেখাতে)।

## Step 2.1 — v31.1 সোর্স পড়ে পাওয়া দুটো bug ও ফিক্স (২৯ নভেম্বর ২০২৬)
এই অংশ নিচের পুরোনো "test হয়নি" তালিকার item 3-5-এর চেয়ে নতুন।

**Bug 1 (গুরুতর, ফিক্সড):** `package.rs` manager APK-র zip comment-এ `versionCode>=31100` চায়। সাধারণ Gradle APK-তে সেটা নেই, তাই release daemon HermesSU-কে **uninstall** করে দিত।
ফিক্স: `scripts/apk_trust.py` (build script daemon-এর cert ও version `build/magisk-trust/`-এ রাখে; workflow APK-তে comment বসিয়ে `apksigner` দিয়ে আবার sign করে, তারপর যাচাই করে)। শুধু CI-র APK চলবে; হাতে `gradle assembleDebug` করা APK ফোনে ব্যবহার করা যাবে না।

**Bug 2 (ফিক্সড):** নতুন patch করা ফোনে `su` থাকে শুধু `/debug_ramdisk` (বা `/sbin`)-এ, যা PATH-এ নেই। ফিক্স: `data/su/RootShell.kt`, `LocalRoot.kt`, `SuPolicies.kt`, `RootCheck.kt`।

**সোর্স থেকে যাচাই হলো:** v31.1-এ request prompt নেই; manager নীরবে allow পায়; manager-এ শুধু `content call ... notify` যায় (logging/notification চালু থাকলে), তাই এখন দুটোই 0; `am start` নেই; v2 signature পড়া হয়; `magisk --sqlite` আউটপুট format ও `policies` schema মেলে; `build.py`-র `ndk` ও `native` subcommand আছে।

## Step 3 — "Finish setup" (২৯ নভেম্বর ২০২৬)
এই অংশ নিচের পুরোনো তালিকার চেয়ে নতুন। Owner জানিয়েছে Step 2.1 পর্যন্ত CI build সফল; **Step 3 এখনো CI-তে চলেনি**।
- কারণ: `bootstages.rs`-এ `/data/adb/magisk/busybox` না থাকলে post-fs-data থেমে যায়, ফলে অন্য app `su` পায় না, module-ও চলে না।
- build script: version name `31.1-hermessu`, `magiskpolicy` build, `util_functions.sh`-এ version বসানো, official busybox 1.36.1.1 (checksum সহ) নামানো।
- `data/su/MagiskSetup.kt`: শুধু `-hermessu` daemon হলে `su` দিয়ে ফাইলগুলো `/data/adb/magisk`-এ বসায়।
- Superuser স্ক্রিন: Finish setup → Restart।
- যাচাই: setup script নকল `/data/adb`-এ (sh ও busybox ash) পাস; নতুন স্ক্রিন শুধু stand-in library দিয়ে type check, আসল Compose দিয়ে নয়। আলাদা review হয়নি।
- জানা সীমা: cable দিয়ে patch করলে preinit device বসে কিনা দেখা হয়নি (module-এর `sepolicy.rule` কাজ না করতে পারে); 32-bit `magisk32` build হয় না; uninstall/restore বাটন নেই।
- আগের কোনো build দিয়ে patch করা ফোনে এই বাটন কাজ করবে না (version name আলাদা); নতুন APK দিয়ে আবার patch লাগবে।

## Step 4 — নতুন ডিজাইন: সাদা, soft glass, haptic (২৯ নভেম্বর ২০২৬)
শুধু UI বদলেছে, root-এর logic (data/ ও ViewModel) ছোঁয়া হয়নি।
- **রং:** পুরো সাদা (#FFFFFF), accent এখন শুধু কালো ink। রঙিন কিছু থাকলে সেটা শুধু ok/bad/mixed সংকেত (ছোট dot, আইকন বা পাতলা বর্ডার)। লাভেন্ডার ও সবুজ gradient ফোন ছবি (`DeviceArt`) বাদ।
- **Glass কার্ড:** `Panel` = হালকা top-to-bottom gradient + ১dp hairline বর্ডার + খুব হালকা shadow। আসল backdrop blur নেই (সাদা পেজের পেছনে blur করার কিছু নেই)।
- **Haptic:** `ui/Haptics.kt`। `view.performHapticFeedback` ব্যবহার করে, কোনো permission লাগে না। Tab/back/row = tick, মূল বাটন = click, switch = toggle (Android 14+-এ আলাদা on/off)। Settings → Feel → Haptic feedback দিয়ে বন্ধ করা যায় (SharedPreferences `hermessu_ui`)। ফোনের সিস্টেম "Touch vibration" বন্ধ থাকলে অ্যাপেও কাঁপবে না।
- **Tab:** Home / Superuser / Settings (আগে Superuser Settings-এর ভেতরে ছিল)। আইকন SVG path, selected হলে মোটা stroke + গাঢ় লেবেল।
- **Native Compose:** বাটন Material 3 `Button`, সুইচ `Switch`, সার্চ `BasicTextField`। সব একই `softClick`/press animation ও haptic ব্যবহার করে।
- **Accessibility/global:** টাচ টার্গেট ≥ ৪৮dp, টেক্সট কনট্রাস্ট AA, রং ছাড়াও লেখা/আকৃতিতে অবস্থা বোঝা যায়, back/chevron আইকন RTL-এ উল্টে যায়।
- **যাচাই:** এই sandbox-এ kotlinc ছিল না, তাই **compile হয়নি**; শুধু brace/paren মেলানো আর হাতে পড়া হয়েছে। প্রথমে CI চালিয়ে compile error থাকলে ঠিক করতে হবে। আসল ফোনে haptic ও চেহারা দেখা হয়নি।

## Step 5 — hsud (সরানো হয়েছে, Step 13 দেখো)
অ্যাপের নিজের root daemon `hsud` এখানে বানানো হয়েছিল, কিন্তু অ্যাপের কোথাও সংযোগ হয়নি। Step 13-এ `hsud.c`, তার Gradle task, NDK ধাপ আর CI যাচাই পুরোপুরি সরানো হয়েছে। অ্যাপের root কল আগের মতোই `su -c` দিয়ে চলে।

## Step 6 — iOS-স্টাইল নতুন UI, Home, Temp/Permanent, Terminal (৩০ নভেম্বর ২০২৬)
root-এর মূল logic (data/su, data/patch, Flasher, daemon) ছোঁয়া হয়নি। **এই sandbox-এ kotlinc/gradle ছিল না: কিছুই compile হয়নি। প্রথমে CI চালাতে হবে।**
- **ডিজাইন:** `ui/Theme.kt` iOS grouped look (ধূসর পেজ, সাদা কার্ড, নীল tint), light/dark/system (Settings → Appearance)। সব রং `C.*` getter, `C.dark` পড়ে। `ui/Components.kt` হাতে আঁকা iOS বাটন/segmented/tab bar, ripple নেই, press-এ dim+scale, haptic আগের মতো।
- **SVG দৃশ্য:** `ui/Art.kt`, প্রতি ধাপের জন্য path-data দিয়ে আঁকা ছবি (240x140)। `StepIndicator` এখন ছবি + ধাপের pill দেখায়, তাই পুরোনো স্ক্রিনগুলো কোড না বদলেই নতুন চেহারা পেয়েছে।
- **Home (`ui/HomeScreen.kt`, `HomeViewModel.kt`):** এই ফোনের তথ্য (`data/device/HostDevice.kt`, root ছাড়া) + root আছে কিনা (`RootProbe.kt`: `su -c id` uid=0 হলে তবেই Rooted; Magisk/KernelSU/APatch চেনে)। নিচে শুধু দুটো কার্ড: Temporary, Permanent। ধাপ নেই; চাপলে ফ্লো খোলে। Permanent চাপলে sheet: "Another phone" (cable) বা "This phone" (LocalRoot)।
- **Temporary root:** নতুন `data/flash/BootOnce.kt`: patched image upload করে fastboot `boot` কমান্ড, কিছু লেখে না। শুধু `boot` partition-এ চলে; `init_boot`-ওয়ালা ফোনে ConnectScreen আগেই জানিয়ে Permanent-এ পাঠায়। অনেক ফোন `fastboot boot` বন্ধ রাখে। **আসল ফোনে চলেনি।** ViewModel-এ `mode`, `bootOnce`, `startBootOnce()`; স্ক্রিন `BootOnceScreen.kt`।
- **Terminal (ট্যাব):** `TerminalViewModel.kt`, `data/terminal/*`, `ui/TerminalScreen.kt`। চার মোড: Shell, Root (persistent `sh`, cd/ভেরিয়েবল থাকে, Ctrl-C = `pkill -P`), Fastboot (cable, `getvar all` ইত্যাদি), ADB (cable)। history (সংরক্ষিত), key bar, `help/clear/history/log`। PTY নেই, তাই vi/top চলে না। বিপজ্জনক কমান্ডে (erase, flashing lock, rm -rf /system, dd of=/dev/…) নিশ্চিতকরণ। পুরোনো Console স্ক্রিন সরানো হয়েছে (তার মরা কোড Step 17-এ মোছা হয়েছে)।
- **MainActivity:** edge-to-edge, 4 ট্যাব (Home/Superuser/Terminal/Settings), কীবোর্ড খোলা থাকলে Terminal-এ tab bar লুকায়।
- **জানা ঝুঁকি / পরের কাজ:** (১) compile error থাকতে পারে, বিশেষ করে `KeyboardOptions(autoCorrectEnabled=…)` ও `ModalBottomSheet`। (২) Unlock/BootImage/Patch/Flash/Verify স্ক্রিনে বাটন এখনো স্ক্রল-এর ভেতরে, নিচে আটকানো নয়। (৩) UI শুধু ইংরেজি; strings.xml-এ সরানো বাকি। (৪) Home খুললে একবার `su` ডাকে; অন্য manager prompt দিতে পারে।

## Step 7 — signing key আলাদা করা: release বনাম dev (৩০ নভেম্বর ২০২৬)
কারণ: daemon-এর `TRUSTED_CERT` আসত repo-তে commit করা `app/debug.keystore` থেকে (পাসওয়ার্ড `android`)। key সবার জানা হলে যে কেউ একই package name + key দিয়ে অ্যাপ বানিয়ে patched ফোনে manager (blanket root) হয়ে যেতে পারে। GPL-এ বিতরণ করলে সোর্স দিতেই হয়, তাই এটা প্রথম আসল ইউজারের আগেই ঠিক করতে হতো।
- **নতুন:** `scripts/make-release-key.sh` (একবার চালাবে, key repo-র বাইরে `~/hermessu-release-key/`-এ; GitHub-এ বসানোর তিনটা secret `github-secrets.txt`-এ), `scripts/signing-env.sh` (release/dev বাছাই; release-এ public debug key নিলে থেমে যায়), `scripts/test_apk_trust.py` (৮টা টেস্ট, sandbox-এ পাস), `SECURITY.md`।
- **বদলেছে:** `build.gradle.kts` (release signing env থেকে; key না থাকলে release **unsigned** থাকে, debug key-তে নামে না; debug build-এ `-dev` suffix আর `BuildConfig.DEV_KEY`), `build-custom-magisk.sh` (config.prop-এর key `signing-env.sh` থেকে), `apk_trust.py` (নতুন `forbid-public` যা APK ও daemon দুটোর cert যাচাই করে), `build.yml` (secret থাকলে `HermesSU-release`, না থাকলে `HermesSU-DEV-INSECURE`; APK-র SHA-256 ও cert fingerprint artifact-এ; key ফাইল শেষে মোছা), `HomeScreen.kt` (dev build-এ লাল সতর্কতা), `.gitignore` (`*.p12`, `*.jks` ইত্যাদি)।
- **Owner-এর করণীয়:** `pkg install openjdk-17` → `bash scripts/make-release-key.sh` → তিনটা secret GitHub-এ বসানো → key ও secrets ফাইলের অফলাইন কপি → push → CI-তে artifact-এর নাম `HermesSU-release` দেখা।
- **মনে রাখার কথা:** key বদলালে আগে patch করা ফোন নতুন APK মানবে না, আবার patch লাগবে। dev আর release-এর patch পরস্পর মানে না।
- **যাচাই:** shell script আর Python টেস্ট sandbox-এ চলেছে, `make-release-key.sh` দিয়ে আসল PKCS12 key বানিয়ে base64 round-trip ও `signing-env.sh` পরীক্ষা হয়েছে। **Gradle/Kotlin/CI-তে চলেনি** (gradle, kotlinc ছিল না)। সম্ভাব্য সমস্যা: `storeType = "pkcs12"`, `getByName("release")` ব্লক, `HomeScreen.kt`-এ `BuildConfig` import, আর `apksigner --ks-pass env:`। CI-তে লাল হলে `Show the actual error` ধাপের আউটপুট দেখো।

## অপরিবর্তনীয় নিয়ম — অটো-আপডেট ও অ্যাপের নাম/আইকন (৩০ নভেম্বর ২০২৬)
Owner-এর জন্য এটা খুব গুরুত্বপূর্ণ: নাম, আইকন, UI, লজিক, সবকিছুর বদল যেন শুধু push করলেই সব ফোনে আপডেট হয়ে যায়।
- **নাম:** `app/src/main/res/values/strings.xml`-এর `app_name`। **আইকন:** `res/mipmap-anydpi-v26/ic_launcher.xml` ও `res/drawable/ic_launcher_fg.xml`। এগুলো APK-র ভেতরেই থাকে, তাই আপডেট ইনস্টল হলে নতুন নাম-আইকন নিজে আসে; আলাদা কিছু লাগে না। ফোনের launcher কিছুক্ষণ পুরোনো আইকন দেখাতে পারে (cache)।
- **কখনো বদলানো যাবে না:** `applicationId = "com.hermessu.app"` (বদলালে সেটা আলাদা অ্যাপ হয়ে যায়, আপডেট আসে না, আর patch করা ফোনের daemon শুধু এই package-কে manager মানে) এবং release signing key।
- নতুন আইকন/নাম দিলে `versionCode` নিজে বাড়ে (CI run নম্বর), তাই আলাদা কিছু করতে হয় না।

## Step 14 — self-update (৩০ নভেম্বর ২০২৬)
- **CI:** `build.yml` release key থাকলে GitHub Release বানায় (tag `build-<versionCode>`): APK, `.sha256`, `.cert-sha256.txt`, `update.json` (`scripts/make_update_manifest.py`)। `versionCode` = run নম্বর + ১০০ (`HERMESSU_VERSION_CODE`), `BuildConfig.UPDATE_URL` = `https://github.com/<repo>/releases/latest/download/update.json`। DEV build কখনো publish বা auto-update হয় না।
- **অ্যাপ (`data/update/`):** `UpdateManifest` (শুধু নিজের repo-র release URL), `UpdateDownloader` (https, Range resume, progress), `UpdateVerifier` (size, SHA-256, package, newer versionCode, cert == manifest == চলমান অ্যাপের cert), `UpdateInstaller` + `UpdateResultReceiver` (PackageInstaller, `USER_ACTION_NOT_REQUIRED`), `Updater` (state machine), `UpdateJobService` (৬ ঘণ্টা, unmetered, persisted)। `AppBusy` + `MainViewModel.busyProbe`: flash/patch/restore/unlock চলার সময় install অপেক্ষায় থাকে।
- **UI:** `ui/UpdateUi.kt` `UpdateCard` — Home-এ (শুধু ডাউনলোড/ready/সমস্যা থাকলে) আর Settings → Updates-এ ("Check for update")।
- **আচরণ:** অ্যাপ খুললে চেক+ডাউনলোড; install বাটনে চাপলে। অ্যাপ স্ক্রিনে না থাকলে background job নিজে install করার চেষ্টা করে; Android প্রম্পট চাইলে update "Ready" থাকে, অ্যাপ খুলে Install চাপতে হয়। শতাংশ শুধু ডাউনলোডের। "Updated to ..." দেখায় নতুন ভার্সনে অ্যাপ প্রথম খুললে।
- **যাচাই:** manifest script নকল ফাইলে চলেছে। Kotlin কোড কোথাও compile বা ফোনে চলেনি (sandbox-এ compiler নেই), CI-তে প্রথম compile। প্রথম ইনস্টল হাতে; প্রথম আপডেটে "Install unknown apps" অনুমতি ও একবার প্রম্পট আসতে পারে।

## পরীক্ষার অবস্থা
- `apk_trust.py`: apksig সোর্স দিয়ে sign করা test APK এবং `package.rs`-এর `read_certificate` (হুবহু কপি) দিয়ে পাস।
- `RootShell`, `SuPolicies`, `LocalRoot`, `RootCheck`: kotlinc 2.0.21 + নকল `su` দিয়ে পাস।
- CI run #25: native Rust/C++ build সফল; `init-ld`-এর ফাইলনাম (`libinit-ld.so`) ভুল থাকায় কপি ধাপে থেমেছিল, ফিক্সড।
- **হয়নি:** পুরো app compile, APK sign ধাপ (CI-তে), আসল ফোন।

## ❗ এখনো test হয়নি (এই sandbox-এ kotlinc/ইন্টারনেট ছিল না)
1. Step 1 + Step 2 কোনোটাই compile/CI-তে চলেনি। প্রথমে CI চালিয়ে error থাকলে ঠিক করতে হবে।
2. কোনো আসল ফোনে চলেনি। প্রথম test: সাথে রাখা spare ফোনে (Tecno/Infinix/Pixel), যেটা হারালে ক্ষতি নেই।
3. unverified অনুমান: manager হিসেবে HermesSU-এর `su -c` সত্যিই prompt ছাড়া চলবে; `magisk` কমান্ড su shell-এর PATH-এ থাকবে; `magisk --sqlite` exit code ০ দেবে।
4. v31.1-এ daemon এখনো provider/`am start` দিয়ে manager-কে log/notify পাঠায় কিনা অজানা। HermesSU-এ এখন কোনো exported provider/activity নেই। ফোনে su চালালে logcat-এ `am start` retry দেখলে এটা ঠিক করতে হবে (provider: `content://com.hermessu.app.provider`)।
5. Magisk master-এ অক্টোবর ২০২৬-এ "full check apk sig block" commit আছে (v31.1-এর পরে)। v31.1 tag-এ আমাদের APK-র signature check পাস করবে কিনা (v1/v2/v3) আসল ফোনে দেখতে হবে।

## ⚠️ সতর্কতা
- Owner-এর Oppo ফোন ইচ্ছাকৃতভাবে root করা হবে না (locked bootloader, bootloop ঝুঁকি)। flash করার আগে সবসময় ঝুঁকি স্পষ্ট বলা।
- পরীক্ষা ছাড়া কোনো দরকারি ফোনে flash নয়।

## পরের চ্যাটে যা করবে
0. Step 7 (release key): secret বসানো হয়েছে কিনা আর CI-তে `HermesSU-release` এসেছে কিনা জিজ্ঞেস করা; না এলে `Show the actual error` ধাপ দেখা।
1. Step 3-এর CI ফলাফল জিজ্ঞেস করা, error থাকলে ঠিক করা।
2. সবুজ হলে spare ফোনে test (Oppo নয়): cable flow (আগে stock boot backup) → reboot → target-এ HermesSU → Settings → Superuser → Finish setup → Restart → Shell on → Verify → অন্য root app দিয়ে পরীক্ষা।
3. সমস্যা হলে `logcat` ও `/cache/magisk.log` দেখা।

## Step 8 — নাম বদল: Root Index → HermesSU (৩০ নভেম্বর ২০২৬)
Owner-এর চূড়ান্ত সিদ্ধান্ত: অ্যাপের নাম **HermesSU**। `scripts/rename-to-hermessu.sh` দিয়ে পুরোটা যান্ত্রিকভাবে বদলানো হয়েছে।
- package: `com.rootindex.app` → `com.hermessu.app` (ফোল্ডার `java/com/hermessu`)। daemon-এর `APP_PACKAGE_NAME` ও version name `31.1-hermessu` এখন এটাই।
- দেখা নাম: Root Index / RootIndex → HermesSU। env: `ROOTINDEX_*` → `HERMESSU_*`। CI artifact: `HermesSU-release`, `HermesSU-DEV-INSECURE`।
- নিজস্ব root daemon `riod`/`hsud` পরে সরানো হয়েছে (Step 13)।
- **পুরোনো নামে patch করা সব ফোন আবার patch করতে হবে** (daemon এখন নতুন package ছাড়া manager মানে না)। পুরোনো নামের অ্যাপ আর HermesSU আলাদা অ্যাপ, একটার ওপর আরেকটা আপডেট হয় না।
- GitHub repo/zip-এর নাম (`Root-Index-main`) ইচ্ছা করে ছোঁয়া হয়নি।
- যাচাই: compile/CI-তে চলেনি। প্রথমে CI চালিয়ে দেখো।

## Step 9 — লেখা কাটা: কম টেক্সট, জেনেরিক তথ্য নেই (৩০ নভেম্বর ২০২৬)
শুধু UI-র লেখা বদলেছে। root-এর logic, data/, ViewModel ছোঁয়া হয়নি। **compile হয়নি (sandbox-এ kotlinc নেই), CI-তে দেখতে হবে।**
- সরানো: ব্যাখ্যার প্যানেল (Before you begin, Where the image comes from, Patch/Flash/BootOnce-এর InfoLine ব্লক), Brand স্ক্রিন ও `BrandGuide` (ফোন root হবে কিনা-ধরনের জেনেরিক তথ্য), About-এর বড় লেখা (এখন শুধু version, licence, source)।
- ছোট করা: Home-এর কার্ড (Temporary/Permanent এক লাইনের কম), সব সতর্কতা ও dialog এক লাইনে। ধ্বংসাত্মক ধাপের নিশ্চিতকরণ (unlock-এ ডাটা মোছা, flash-এ partition overwrite, Local root-এর backup শর্ত) রাখা হয়েছে, শুধু ছোট।
- `SettingsRow` ও `ToggleRow`-এর subtitle এখন ঐচ্ছিক।
- পরের ধাপ: SVG দিয়ে আঁকা অ্যানিমেশন, আর ডিজাইনের বাকি অংশ।

## Step 10 — নতুন Home: আঁকা root অবস্থা, spec sheet, root কতক্ষণ থাকবে (৩০ নভেম্বর ২০২৬)
**compile হয়নি (sandbox-এ kotlinc নেই), আসল ফোনে চলেনি। প্রথমে CI চালাতে হবে।** root-এর মূল logic ছোঁয়া হয়নি।
- `ui/HomeArt.kt` (নতুন): `RootHero`, SVG path data দিয়ে আঁকা ফোন + রিং। যাচাই চলার সময় একটা চাপ ঘোরে; উত্তর এলে রিং বন্ধ হয় আর চিহ্ন (tick / bar+dot / cross) নিজে নিজে আঁকা হয়।
- `ui/HomeScreen.kt` (নতুন করে লেখা): বড় অবস্থা + `HoldPill`, তারপর ফাঁকা spec sheet (প্রতিটা তথ্য একটা tile, আইকন + ছোট ক্যাপশন + বড় মান, চাপলে কপি), শেষে Temporary/Permanent।
- `data/device/BootState.kt` (নতুন): `RootHold { PERMANENT, TEMPORARY, JAILBREAK, UNKNOWN }`। রুল: root আছে আর এই ফোনের বর্তমান slot-এর boot/init_boot ইমেজে root নেই (`magiskboot cpio test` = 0 আর `kernelsu.ko` নেই) → Temporary; KernelSU হলে Jailbreak। ইমেজে root আছে → Permanent। APatch সবসময় Permanent। পড়া বা unpack না গেলে UNKNOWN, অনুমান নয়।
- `HomeViewModel.kt`: `hold` যোগ হয়েছে; root পাওয়ার পর পটভূমিতে বের হয়।
- **অযাচাইকৃত:** (১) `magiskboot cpio ... test` এর exit code (0 stock, 1 Magisk) আর `exists kernelsu.ko` স্মৃতি থেকে লেখা, v31.1 সোর্সে মেলানো হয়নি। (২) KernelSU-র নিজের runtime mode (GKI/lkm/late-load) ফোনের ভেতর থেকে পড়ার কোনো যাচাই-করা কমান্ড পাইনি, তাই partition দেখে সিদ্ধান্ত। (৩) kernel বদলে KernelSU বসানো (GKI mode) ফোন ভুল করে Jailbreak দেখাবে। (৪) Home খুললে root থাকলে boot partition একবার কপি হয়, ভারী ফোনে কয়েক সেকেন্ড লাগতে পারে।

## Step 11 — bugs found in review, vbmeta step (৩০ নভেম্বর ২০২৬)
**compile হয়নি (sandbox-এ kotlinc নেই), আসল ফোনে চলেনি। প্রথমে CI চালাতে হবে।** Step 10-এর CI-তে `Components.kt`-এ `animateColorAsState`-এর import ভুল ছিল (`androidx.compose.animation.animateColorAsState` হবে, `animation.core` নয়); Owner ঠিক করেছে।
- **partition-size hex:** AOSP fastboot `partition-size`-কে সবসময় hex পড়ে (`0x` না থাকলে নিজে বসিয়ে নেয়)। আগে `parseSize` `0x`-ছাড়া সংখ্যাকে decimal ধরত, ফলে ভুল ছোট সাইজে flash আটকে যেত। এখন `BootImageFetcher.parsePartitionSize` (hex) `detectTarget` ও Patch-এর `hasVbmeta` যাচাইয়ে। `max-download-size`/`max-fetch-size` আগের `parseSize`-এই (`0x` হলে hex, নয়তো decimal, AOSP-র `ParseUint`-এর মতো)।
- **vbmeta (ঐচ্ছিক ধাপ, Flash স্ক্রিনের নিচে):** `data/boot/VbmetaImage.kt` (magic `AVB0`, libavb major 1, flags offset 120-এ BE32, `|= 3`), `Flasher.flashVbmeta`, `BootImageFetcher.detectVbmeta`, ViewModel-এ `VbmetaState`/`pickVbmeta`/`startVbmeta`। Owner `vbmeta.img` দেয় (ফোনের নিজের firmware থেকে); "Turn verification off" শুধু byte 123-এর দুই bit বদলায়, "Put the stock vbmeta back" ফাইল অপরিবর্তিত লেখে। বদলানো কপি `fastboot --disable-verity --disable-verification`-এর ফল-এর সাথে বাইট-বাই-বাইট মেলে (Python-এ যাচাই), বদলায় শুধু byte 123। Magisk-এর install গাইডও vbmeta-র জন্য এই কমান্ড দেয় ও বলে ডাটা মুছতে পারে।
- **কেন সতর্কতা:** বদলানোয় image-এর signature মেলে না; unlocked bootloader এটা মানে, ফ্লো unlock আবার চেক করে। `vbmeta_system` ইমেজ ভুল করে দিলে ধরা পড়বে না (header একই ধরনের), তাই UI-র লেখায় "ফোনের নিজের vbmeta.img" বলা আছে।
- **`cpio test` exit code যাচাই হলো:** Magisk-এর নথি অনুযায়ী 0 = stock, bit 0 = Magisk, bit 1 = unsupported; `exists` 0 মানে আছে। `BootState`-এর যুক্তি মেলে।
- **README ঠিক হলো:** আর "bundled Magisk app" লেখা নেই; HermesSU নিজেই manager।
- `hsud` তখনো অ্যাপে ব্যবহার হতো না; পরে Step 13-এ সরানো হয়েছে।
- **এখনো অযাচাইকৃত:** v31.1 daemon-এর APK signature block check, `fastboot boot` (Temporary) কোন ফোনে চলে, preinit device, 32-bit।

## Step 12 — বাকি অযাচাইকৃত জিনিস সার্চে মেলানো (৩০ নভেম্বর ২০২৬)
কোড বদলানো হয়নি, শুধু যাচাই। Kotlin compile এখনো হয়নি (sandbox-এ kotlinc নেই)।
**মিলেছে:**
- **ভার্সন পিন ঠিক:** Magisk v31.1 (২৫ অক্টোবর ২০২৬) এখনো সর্বশেষ stable। v31.2 পাওয়া যায়নি। `MAGISK_REF="v31.1"` tag-ই ধরে।
- **APK signature block চেক:** "core: full check apk sig block" (PR #10186, commit a5f25e2) merge হয়েছে ২৬ অক্টোবর, অর্থাৎ v31.1 রিলিজের (২৫ অক্টোবর, commit 0972f67) পরে। তারিখ থেকে বোঝা যায় এটা v31.1 tag-এ নেই (tag-এর সোর্স নিজে পড়িনি)। **ভবিষ্যতে Magisk ভার্সন বাড়ালে** এই কড়া চেক আমাদের zip-comment বসানো ও `apksigner`-এ আবার sign করা APK-র ওপর আবার যাচাই করতে হবে।
- **patch script-এর ফাইল:** master-এর `boot_patch.sh`-এর তালিকা `boot_patch.sh`, `util_functions.sh`, `magiskinit`, `magisk`, `init-ld`। stub.apk নেই। এটা `BootPatcher.ASSET_FILES`-এর সাথে মেলে (v31.1 tag-এর ফাইল নিজে পড়া হয়নি, master দেখা হয়েছে)।
- **preinit device:** Magisk-এর নথি অনুযায়ী pre-init storage শুধু module-এর `sepolicy.rule` boot-এর আগে পড়ার জন্য। cable দিয়ে patch করলে `PREINITDEVICE` ফাঁকা থাকে (wrapper-এ `BOOTMODE=false`), তাই `sepolicy.rule`-ওয়ালা module এর rule নাও পেতে পারে। su নিজে এতে আটকায় বলে প্রমাণ পাইনি, কিন্তু আসল ফোনে ছাড়া নিশ্চিত নই।
**Sandbox-এ চালানো:** `test_apk_trust.py` ৮টাই পাস; তিনটা shell script-এর syntax ঠিক।
**এখনো আসল ফোন ছাড়া জানা যায় না:** `fastboot boot` কোন ফোনে চলে, v31.1 daemon-এর manager চেক আমাদের APK-তে পাস করে কিনা।

## Step 13 — Restore stock (এই ফোনেই), hsud সরানো (৩০ নভেম্বর ২০২৬)
**compile হয়নি (sandbox-এ kotlinc নেই), আসল ফোনে চলেনি। CI সবুজ হওয়া দরকার।** আগের চ্যাটের কাজ লিমিটে কেটে যায়; শুধু `RestoreScreen.kt` সেভ ছিল, বাকিটা এই ধাপে আবার লেখা হয়েছে।
- **Restore (cable ছাড়া):** Home-এ root চালু থাকলে "Restore stock" কার্ড আসে → `RestoreScreen`। ফোনের নিজের partition-এ stock image লেখে (`LocalRoot.write`: hash আবার মেলানো, partition-এর চেয়ে বড় হলে অস্বীকার, লেখার পর পড়ে মেলানো)। শেষে "Restart this phone"।
- **image কোথা থেকে:** (১) এই ফোনে আগে সেভ করা stock কপি `files/local/stock_<partition>.img`, নয়তো (২) ফাইল বেছে নেওয়া। দুটোই `BootImageCheck` আর নতুন `BootState.classify` দিয়ে যাচাই হয়। **root-ওয়ালা (patched) image অস্বীকার করা হয়।** পড়া না গেলে (UNKNOWN) নোট দিয়ে অনুমতি দেয়, লেখার আগে নিশ্চিত করতে হয়।
- **stock কপি রক্ষা:** `MainViewModel.backupLocalBoot` আর live partition দিয়ে সরাসরি পুরোনো stock কপি ওভাররাইট করে না। নতুন পড়াটা `.new` ফাইলে যায়, `classify` করে: STOCK হলে তবেই কপি বদলায়; PATCHED/UNKNOWN আর আগের কপি থাকলে আগেরটা রাখা ও ব্যবহার হয় (নোট দেখায়); PATCHED আর কোনো আগের কপি নেই হলে patch আটকায় (root-এর ওপর root হবে না); UNKNOWN আর আগের কপি নেই হলে সেভ হয় নোট সহ।
- **`BootState`:** public `BootImageKind { PATCHED, STOCK, UNKNOWN }`, `classify(context, file)`, `inspectLive(context)`। প্রতিবার আলাদা scratch folder (Home আর Restore একসাথে চালালে ধাক্কা লাগে না)।
- **hsud সরানো:** `cpp/hsud.c`, `BuildHsudTask`, NDK 27.2.12479018 ধাপ, `ndkVersion`, `libhsud.so` চেক, আর CI-র "Check hsud inside the APK" মুছে গেছে। Magisk-এর নিজের NDK (`build-custom-magisk.sh`) আলাদা, ছোঁয়া হয়নি।
- **এখনো অযাচাইকৃত:** পুরো Kotlin compile; `su` দিয়ে `dd`-এ তৈরি root-মালিকানার `.new` ফাইল `Files.move` করা SELinux-এ চলে কিনা (না চললে copy+delete-এ নামে); আসল ফোনে restore, reboot আর reboot-এর পর boot।

## Step 15 — Terminal-এ তৈরি কমান্ডের সারি, Vivo কমান্ড (৩০ নভেম্বর ২০২৬)
**compile হয়নি (sandbox-এ kotlinc নেই), আসল ফোনে চলেনি। CI-তে প্রথম compile।** root-এর logic ছোঁয়া হয়নি।
- `data/terminal/QuickCommands.kt` (নতুন): প্রতি মোডের জন্য গ্রুপ (Info, Slot, Reboot, Lock, Vivo, Root)। শুধু সেই কমান্ডই আছে যা এই terminal সত্যিই পাঠাতে পারে (flash/boot/fetch অস্বীকার করা হয়; ADB মোডে `adb` লেখা লাগে না, কারণ শেল কমান্ড)।
- `ui/TerminalScreen.kt`: prompt-এর নিচে `QuickBar` (গ্রুপ pill + কমান্ড chip + এক লাইনের নোট)। chip চাপলে শুধু prompt-এ বসে (`TerminalViewModel.fill`), Send চাপলে তবেই চলে।
- `TerminalRules.kt`: `bbk`/`vivo_bsp` lock-unlock আর `set_active`-এর জন্য নিশ্চিতকরণ dialog যোগ হয়েছে (আগে `oem` ছাড়া ধরা পড়ত না)।
- **Vivo fastboot:** `bbk unlock_vivo` (পুরোনো), `bbk vivo_bsp unlock_vivo` (নতুন), `vivo_bsp unlock_vivo`, `bbk lock_vivo`, `vivo_bsp lock_vivo`। উৎস: কয়েকটা গাইড সাইট আর ফোরাম, Vivo-র অফিশিয়াল নথি নয়। **অযাচাইকৃত:** তারে ঠিক কোন লেখা (`bbk unlock_vivo` নাকি অন্য রূপ) যায়, আর কোন মডেলে চলে। ২০২৬-এর নতুন Vivo ফোনে এগুলো প্রত্যাখ্যানের রিপোর্ট আছে।
- **Vivo prop (ADB/Shell):** `ro.vivo.os.name`, `ro.vivo.os.version`, `ro.vivo.product.platform`। খালি এলে ফোনে নেই।

## Step 16 — ফ্লোটিং ট্যাব বার (SukiSU Nova-র মতো) আর Modules ট্যাব (১ ডিসেম্বর ২০২৬)
**compile হয়নি (sandbox-এ kotlinc নেই), আসল ফোনে চলেনি। CI-তে প্রথম compile।**
- `ui/Components.kt`: `BottomNav` এখন ফ্লোটিং ক্যাপসুল (SukiSU Nova `BottomBarMaterial.kt`-এর `FloatingNavItem`-এর মতো লেআউট ও অ্যানিমেশন, নিজের রঙ `C.pill`/`C.ink`)। ক্রেডিট `NOTICE.md`-তে। ৫ ট্যাব: Home / Superuser / Modules / Terminal / Settings। ৫ ট্যাব ৩৬০dp ফোনে ধরাতে padding আর লেবেল (১৩sp) ছোট করা, **৩২০dp-র ছোট স্ক্রিনে চাপা পড়তে পারে, যাচাই হয়নি**।
- `data/su/MagiskModules.kt` (নতুন): `/data/adb/modules/<id>/` পড়ে (`module.prop` + `disable`/`remove`/`update` marker), on/off = `disable` বানানো/মোছা, remove = `remove` marker (আবার চাপলে undo), install = `magisk --install-module ZIP`। module id শুধু `[A-Za-z0-9_][A-Za-z0-9._-]*` হলে শেলে যায়। `magisk --install-module` কমান্ডটা সার্চে মিলেছে (Magisk-এর CLI)। list-এর শেল স্ক্রিপ্ট নকল ফোল্ডারে চালিয়ে আউটপুট মেলানো হয়েছে।
- `ui/ModulesScreen.kt` (নতুন): তালিকা, switch, Remove/Undo, "Install from storage" (ফাইল বেছে, confirm dialog, জিপ cache-এ `module-install.zip` নামে কপি করে ইন্সটল, শেষে মুছে দেয়, লগ দেখায়), বদলালে "Restart to apply" + Restart বাটন। root না থাকলে Superuser-এর মতোই "Root is not available here"।
- `ui/Icons.kt`: `Puzzle`/`PuzzleOn`। `MainActivity.kt`: `RootTab.MODULES`।
- **অযাচাইকৃত:** (১) `magisk --install-module` এই বিশেষ patched daemon-এ আসল ফোনে চলে কিনা, (২) নতুন ইন্সটল হওয়া module Magisk-এর `update` marker দিয়ে `/data/adb/modules`-এ দেখা যায় কিনা (না দেখা গেলে `modules_update` পড়তে হবে), (৩) module-এর নিজের বাড়তি ফিচার (WebUI, action) নেই, (৪) পুরো Kotlin compile।

## Step 26 — সব নন-সংবেদনশীল ফাইল + ৫ GB পর্যন্ত বড় ফাইল (৩ ডিসেম্বর ২০২৬)
**kotlinc/gradle ছিল না: Kotlin compile হয়নি, CI-তে প্রথম যাচাই। Worker v3 (`worker.js`, repo-র বাইরে, Termux থেকে ডেপ্লয়) শুধু Node-এ syntax ও SigV4 test করা (AWS-এর অফিশিয়াল test vector মিলেছে); আসল R2-তে চালানো হয়নি।**
- **কেন কম ফাইল দেখাচ্ছিল (Owner-এর অভিযোগ, ঠিক ছিল):** (১) allow-list শুধু boot chain; (২) `MAX_RAW` = ১০০,০০০,০০০ বাইট (দশমিক MB), অথচ `boot` পার্টিশন ৯৬ MiB = ১০০,৬৬৩,২৯৬ আর `vendor_boot` ১০০ MiB = ১০৪,৮৫৭,৬০০, তাই এ দুটো চুপচাপ বাদ পড়ত। MB/MiB গুলিয়ে যাওয়া আমাদের ভুল।
- **এখন শেয়ার হয়:** Boot chain (আগের মতো header/vbmeta/stock চেকসহ) + Bootloader + Modem & firmware (শুধু সাইজ ও SHA-256 চেক, কারণ এদের সাধারণ header নেই)। `UploadRules.OPEN_NAMES/OPEN_PREFIX` আর worker.js-এর `OPEN_NAMES/OPEN_PREFIX` হুবহু কপি: একটা বদলালে অন্যটাও বদলাও।
- **কখনো না:** identity/calibration (efs, persist, modemst*, nvram, fsg, fsc, devinfo...), userdata, frp/misc/metadata, `ddr`, `storsec`, `seccfg`, `uefivarstore`, `keystore`, `xbl_ramdump` (ডিভাইস-নির্দিষ্ট বা ব্যক্তিগত তথ্য থাকতে পারে), আর System/super (বিশাল, ১০ GB ফ্রি স্টোরেজ এক ফোনেই ভরে যাবে, OTA থেকেই পাওয়া যায়)।
- **সীমা:** `MAX_RAW` = ৫,০০০,০০০,০০০; `MAX_PARTS` = ৬৪। ৯৫ MB পর্যন্ত আগের পথে (Worker হয়ে `PUT /v1/blob`)। এর বেশি হলে Worker একটা presigned R2 URL দেয় (`put_url`), অ্যাপ সরাসরি R2-তে `PUT` করে (`x-amz-checksum-sha256` হেডারসহ, যা সইয়ের অংশ), তারপর `POST /v1/finish/<sha>` দিয়ে Worker `head()`-এ R2-এর রাখা SHA-256 মিলিয়ে magic/vbmeta দেখে গোনে। Worker-এ চারটা সেটিং লাগে: `R2_ACCOUNT_ID`, `R2_BUCKET_NAME`, `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY`। না থাকলে বড় ফাইল `too_big` হয়ে SKIPPED, ছোটগুলো আগের মতো যায়।
- **বড় ফাইল আগে থেকেই R2-তে থাকলে** আবার পাঠানো হয় না: রিপোর্টটাই একটা ভোট (`status: voted`)। তাই বড় ফাইলে "৩ ফোন আসল বাইট পাঠিয়েছে" শর্ত নরম (শুধু হ্যাশ জানা লাগে)। ছোট ফাইলে আগের মতোই (সেখানেও আগে থেকে থাকলে বাইট আসলে মেলানো হয় না)।
- **অযাচাইকৃত (আসল R2/ফোনে):** (১) R2 presigned PUT-এ `x-amz-checksum-sha256` মানে কিনা ও binding-এর `head().checksums.sha256` দেয় কিনা; না দিলে `checksum_missing` আসবে ও ফাইল মুছে যাবে (নিরাপদ ব্যর্থতা)। (২) ফোনে ফাইলের সমান ফাঁকা জায়গা লাগে (cache-এ কপি হয়; না থাকলে SKIPPED লেখা আসে)।

## Step 27 — পুরো ম্যানেজার UI বদলানো (Miuix + Material3 Expressive), Theme Store সহ (৫ ডিসেম্বর ২০২৬)
**kotlinc/gradle/Android SDK sandbox-এ ছিল না: কিছুই compile হয়নি। CI-র প্রথম run-এ error আসার আশা করো; `Show the actual error` ধাপের `e:` লাইনগুলো আগে দেখো। শুধু static যাচাই (import ও resource মেলানো) হয়েছে।**
- **কী হয়েছে:** donor ম্যানেজারের পুরো UI (~৬০০ ফাইল) `app/src/main/java/com/hermessu/app/manager/` প্যাকেজে এসেছে: floating bottom bar, Home/Superuser/Modules/Settings, দুই UI mode (Miuix ও Material), Theme Store (অ্যাকাউন্ট, আপলোড, trial), Color palette, App profile, Module repo, Flash/Install পর্দা, ৪৭টা ভাষা। `ManagerApplication` এখন Application; launcher activity `manager.ui.MainActivity`। পুরোনো `com.hermessu.app.MainActivity` (ও তার Kotlin কোড) আছে, কিন্তু launcher নয়, exported নয়।
- **Root engine:** JNI `Natives` সরিয়ে Kotlin shim (`manager/Natives.kt`), যার পেছনে `manager/RootEngine.kt` (cache করা root probe + `SuPolicies`)। Superuser তালিকা = `magisk --sqlite` policy। Modules = `MagiskModules` (`/data/adb/modules`, `magisk --install-module`)। `ManagerApplication` শুরুতে ব্যাকগ্রাউন্ডে `RootEngine.refresh()` চালায়; splash সর্বোচ্চ ৩ সেকেন্ড অপেক্ষা করে।
- **তোমার পুরোনো ফ্লো:** Unlock/Patch/Flash/Boot once/Verify/Local root/Restore এখন `manager/ui/screen/rootflow/RootFlowHost.kt`-এ। Home-এর Install বোতাম ও About route সেখানে যায়। এই পর্দাগুলো নিজেদের পুরোনো styling-এ আছে।
- **Theme Store:** donor-এর নিজস্ব সার্ভার ব্যবহার করে (owner-এর সিদ্ধান্ত)। সার্ভার অচেনা client ফেরত দিতে পারে। protocol চিহ্ন (`.sukisu` ফাইল, MIME, `X-Sukisu-*` header, `SukiSUThemeAdmin`, সার্ভার URL) ইচ্ছা করে বদলানো হয়নি, বদলালে স্টোর কাজ করবে না।
- **নিষ্ক্রিয় (kernel-only):** KPM, SuSFS, kernel flash, dynamic manager, app profile-এর kernel অংশ। পর্দা আছে, ব্যাকএন্ড stub। পরে লুকানো যায়।
- **Update:** donor-এর নিজস্ব update/CI-updater বন্ধ (`checkNewVersion` ফাঁকা)। তোমার `Updater` (GitHub release `update.json`) হুক করা।
- **Toolchain বদলেছে:** AGP 9.4.1 (built-in Kotlin), Kotlin 2.4.20, Gradle 9.7.1, JDK 21 (Magisk বিল্ডের জন্য JDK 25 আগের মতোই), compileSdk 37, Compose BOM 2026.09, miuix 0.9.4। `minSdk 26`, `targetSdk 34` আগের মতো। `applicationId`, signing, `HERMESSU_VERSION_CODE`, `UPDATE_URL` অপরিবর্তিত। `gradle/libs.versions.toml` নতুন। CI-তে Android 37 platform ইনস্টলের ধাপ যোগ।
- **পরের ধাপ:** (১) CI চালিয়ে compile error ঠিক করা (সম্ভাব্য: AGP 9 DSL, miuix API, `R` রেফারেন্স)। (২) APK ফোনে খুলে root probe, Superuser, Modules যাচাই। (৩) kernel-only পর্দা লুকানো।

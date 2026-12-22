# Google Play — publishing kit (version 2.5)

Everything the owner needs to put **Learn Fast Academy** on Google Play.
Upload file: `LearnFastAcademy-2.5-play.aab` (the Play edition: no self-updater, no "install other apps" permission).
Package name: `site.learnfastacademy.app` · version 2.5 (code 15) · target Android 16 (API 36).

---

## 1. Steps in order

1. **Create the app** — Play Console → *Create app* → name "Learn Fast Academy", default language English (UK or US),
   type **App**, **Free** (the app is free to download; paid courses are in-app products).
2. **App signing** — when you upload the first AAB, choose **"Use existing app signing key"** (Export and upload a key from
   Java keystore). Google gives you an *encryption public key* and the `pepk.jar` tool. Send me that public key and I will
   make the encrypted key file for you, or run it yourself with the private keys backup. This keeps the website APK and the
   Play app on the **same key**, so people can move between them without uninstalling.
3. **Closed test first** (required for new *personal* developer accounts): *Testing → Closed testing* → upload the AAB →
   add **at least 12 testers** (their Gmail addresses) → they must keep the app installed for **14 days**.
   After that, *Apply for production*. (Organisation accounts can skip this.)
4. Fill in every item under *Policy → App content* (answers in section 4).
5. Fill in the *Store listing* (texts in section 2, graphics in section 3).
6. **Paid courses** (Google Play Billing) — see section 5. Can be done after the first upload.
7. Send for review. First reviews usually take a few days.

---

## 2. Store listing texts

**App name** (max 30): `Learn Fast Academy`

**Short description** (max 80):
`Home & online tuition: classes, video lessons, homework, tests, fees and courses.`

**Full description** (max 4000):

```
Learn Fast Academy is the official app of our home and online tuition academy in Karachi.
Students, teachers and parents use it every day to keep learning on track.

FOR STUDENTS
• Your classes, syllabus and timetable in one place
• Books, notes and video lessons — download them and study offline
• Homework: take a photo with the camera and hand it in
• Timed MCQ tests with instant results
• Progress, attendance and leaderboard
• Live classes from inside the app
• Notices, academy news and education updates
• Fees: see your invoices and send payment proof
• Freelancing and skills courses

FOR TEACHERS
• Manage your classes, syllabus, lessons and tests
• Take attendance
• See questions and messages from your students

SAFE AND PRIVATE
• Accounts are approved by the academy
• Class discussion rooms with report and block
• Delete your account at any time from Settings

Need a tutor? Want to teach with us? Visit learnfastacademy.site.
```

**Category:** Education · **Tags:** Education, Study, Tutoring (choose from Play's list).
**Contact email:** admin@learnfastacademy.site · **Website:** https://learnfastacademy.site
**Privacy policy URL:** https://learnfastacademy.site/privacy/

---

## 3. Graphics

| Item | File / what to do |
|---|---|
| App icon 512×512 | `app-icon-512.png` (in this folder) |
| Feature graphic 1024×500 | `feature-graphic-1024x500.png` (in this folder) |
| Phone screenshots | **2 to 8 needed** — take them on a phone with the demo student account: Home, a class with lessons, a video, a test, homework upload, fees. Do not show real students' names or phone numbers. |
| 7" / 10" tablet screenshots | Optional (only needed to be featured on tablets). |

---

## 4. App content answers

**Privacy policy:** https://learnfastacademy.site/privacy/

**App access** → *All or some functionality is restricted* → add instructions:
"Accounts are approved by the academy. Use this demo student account: Username `…` Password `…`."
→ **Before review, create a demo student** in Admin → Students (put it in a demo class with a few lessons and a test),
and paste its username and password here. Never give the admin login.

**Ads:** *No, my app does not contain ads.* (AdSense is only on the public website, never inside the app.)

**Content rating:** questionnaire → category *Reference, News, or Educational*. Answer **No** to violence, sexual content,
drugs, gambling, bad language. For *"Can users interact or exchange content?"* answer **Yes** (class discussion rooms,
moderated, with report and block). *"Shares user location?"* **No**. *Digital purchases?* **Yes** (paid courses).

**Target audience:** choose **13–15, 16–17 and 18+**. Do **not** tick ages under 13 — that brings the stricter
"Designed for Families" rules (and our sign-up is not built for young children without a parent). If you want under-13
students later, ask first: it needs parental consent screens.

**News app?** **No** (it is an education app; the news section is academy and education updates).

**Government app / Financial features / Health:** No.

**Data deletion:** *Yes, users can request deletion* → URL https://learnfastacademy.site/delete-account/
(also in the app: Settings → Delete my account).

**Foreground service permission** (Play asks because of `FOREGROUND_SERVICE_DATA_SYNC`):
type **Data sync** → "Shows a progress notification while the user's own downloads of lessons (books and videos for offline
study) and homework / payment-proof uploads are running, so they finish if the user leaves the app. Started only by the user."
Demo video: record 20–30 seconds on a phone — tap *Download* on a lesson video, press Home, show the progress notification.
Upload it to YouTube as *Unlisted* and paste the link.

**Camera / microphone:** used only when the user takes a homework / payment photo and in live classes. (These are normal
permissions; no special form.)

### Data safety form

Data is **encrypted in transit** (HTTPS): Yes. **Users can request deletion:** Yes. Data is **not sold**, **not shared** with
third parties for advertising.

| Data type | Collected | Shared | Why | Optional? |
|---|---|---|---|---|
| Name | Yes | No | Account management, App functionality | Required |
| Email address | Yes | No | Account management | Optional |
| Phone number | Yes | No | Account management, App functionality (sign-in, parent contact) | Required |
| Other info (date of birth, class, school, parent's name/phone) | Yes | No | App functionality | Required |
| Purchase history | Yes | No | App functionality (fees, paid courses) | Required |
| Photos | Yes | No | App functionality (homework, payment proof, profile photo) | Optional |
| Files and docs | Yes | No | App functionality (homework files) | Optional |
| Messages (other in-app messages) | Yes | No | App functionality (class discussion rooms) | Optional |
| App activity (in-app actions: test results, progress, attendance) | Yes | No | App functionality, Analytics for the academy | Required |
| Audio | No (live-class audio is streamed live, not stored) | | | |
| Location, contacts, health, web history, crash logs | **No** | | | |

Note on *"Shared"*: payment card details never reach us (Google Play handles them). Live classes run through 8x8/JaaS as a
service provider — Play counts service providers as **not shared**.

---

## 5. Paid courses with Google Play Billing

The Play app sells **Freelancing Courses** only through Google Play (Google keeps a 15% service fee). The website and
website APK keep JazzCash / bank as before. Monthly **tuition fees** are a real-world service, so they stay as they are
(invoice + payment proof) — Play allows that, but if a reviewer questions it, reply that fees are for home/online tuition
by live teachers.

1. **Payments profile:** Play Console → *Settings → Payments profile* (merchant account) — needed before you can sell.
2. **Create products:** after the first AAB is uploaded, *Monetize → Products → In-app products → Create*.
   - Product ID: lower-case, e.g. `course_web_design` (it can never be changed or reused).
   - Type: one-time product (the app *consumes* it after the course is unlocked, so renewals can be bought again).
   - Price in PKR. Status **Active**.
3. **Link the course:** website → Freelancing Courses → edit the course → *Google Play product ID* → paste the same ID.
   Courses without an ID show "can't be bought in this app yet" in the Play app.
4. **Let the server check purchases** (the app is never trusted on its own):
   - Play Console → *Setup → API access* → link (or create) a Google Cloud project.
   - In Google Cloud → *IAM → Service accounts* → create one → *Keys → Add key → JSON* → download.
   - Back in Play Console → *Users and permissions* → invite the service account's email → app permissions
     **View financial data** and **Manage orders and subscriptions**.
   - Website → Admin → Integrations → **Google Play (course purchases)** → package name `site.learnfastacademy.app`,
     paste the whole JSON file → Save. (It is stored encrypted; it is never shown again.)
   - It can take up to 24 hours before Google accepts the new service account.
5. **Test:** Play Console → *Settings → License testing* → add your Gmail. Buy a course in the closed-test app with a test
   card — nothing is charged, and the course should open within seconds. Admins get an in-app notification.

---

## 6. After the app is live

- New versions: build the Play AAB (`./gradlew :app:bundlePlayRelease`) with a higher versionCode and upload it in Play
  Console. The Play app updates through the Play Store; the website APK keeps its own updater.
- Keep `/privacy/` true to what the app collects. If a new feature collects new data, update the privacy page **and** the
  Data safety form.
- Answer reports in Discussion → Reports (teachers and admins) — Play expects reported content to be reviewed.
- The academy mailbox admin@learnfastacademy.site is a free trial until 2027-12-11. Renew it (or change the contact email in
  Play Console and on `/privacy/`) before then.

---

## 7. Phone screenshots (made from the real app)

`screenshots/00_sign_in.png` … `07_more.png` (1080 × 1920, 9:16) show the real app screens with made-up demo data
(Class 10 Science, demo student "Ayesha Khan"). They were rendered on a computer from the app's own code:

1. Fresh local database + local API (see CLAUDE.md §6), then `LFA_ADMIN_PASSWORD=<local admin password> python3 backend/tests/seed_store_demo.py` (local only, never the live site).
2. `cd android && ./gradlew :app:testPlayDebugUnitTest --tests site.learnfastacademy.app.StoreShotsTest
   -PLFA_API_BASE_URL=http://127.0.0.1:8088/api/ -PlfaShots=/path/out -PlfaUser=ayesha.demo -PlfaPass=DemoPass2026`

The test is skipped in normal test runs. Never put a real account's password in a file; pass it on the command line.

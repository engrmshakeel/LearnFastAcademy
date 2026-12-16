"""Builds the public, search-friendly pages of learnfastacademy.site (SEO + AI answers).
Run:  python3 backend/seo/build_pages.py      (writes into backend/public_html, then deploy those files)
Edit the facts in FACTS / PAGES below, never invent numbers, reviews or areas we do not serve.
Every page gets: title, description, canonical, Open Graph + Twitter card, JSON-LD (organization, breadcrumb,
FAQ and page-specific data), a visible FAQ, contact details and links to the other pages.
"""
import json, os, html, datetime

ROOT = os.path.join(os.path.dirname(__file__), "..", "public_html")
V = "30"                                   # same ?v=N as every other asset (CLAUDE.md section 4)
SITE = "https://learnfastacademy.site"
UPDATED = "2026-12-16"
FACTS = {
    "name": "Learn Fast Academy",
    "street": "Shahrah-e-Faisal",
    "address": "Shahrah-e-Faisal, Karachi, Pakistan",
    "email": "admin@learnfastacademy.site",   # v2.5: public contact for privacy and account questions (owner's choice)
    "city": "Karachi", "region": "Sindh", "country": "PK",
}
CLASSES = ["KG and Nursery / Prep", "Class 1–5 (primary)", "Class 6–8 (middle)", "Class 9–10 (Matric / SSC)",
           "Class 11–12 (Intermediate / HSSC)", "O Level", "A Level"]
SUBJECTS = ["English", "Mathematics", "Physics", "Chemistry", "Biology", "Computer Science", "Urdu", "Sindhi",
            "Pakistan Studies", "Islamiat", "General Science", "Social Studies"]
QURAN = ["Nazra Quran", "Hifz-ul-Quran", "Tajweed", "Quran Translation", "Arabic", "Islamic Studies"]
FREELANCE = ["Freelancing for Beginners", "Graphic Designing", "Web Designing", "WordPress Development",
             "Website Development", "Android App Development", "Video Editing", "AI Video Generation",
             "AI Tools & Automation", "Digital Marketing", "SEO", "Social Media Marketing", "Content Creation",
             "E-Commerce", "Virtual Assistance", "Amazon and E-Commerce Training"]
APP_FEATURES = ["Books and notes for every chapter", "Video lessons you can watch online or download for offline study",
                "Homework with camera upload and teacher feedback", "Timed MCQ tests with instant results",
                "Progress, scoreboards and a class leaderboard", "Attendance and fee records",
                "Live online classes in the browser or the app", "Notices, academy news and education updates"]

ORG_ID = SITE + "/#organization"
ORG = {
    "@type": "EducationalOrganization", "@id": ORG_ID, "name": FACTS["name"], "url": SITE + "/",
    "logo": SITE + "/assets/img/icon-512.png", "image": SITE + "/assets/img/og-image.png",
    "description": "Karachi-based tuition academy and online learning platform: home tutors in Karachi, live online classes "
                   "across Pakistan and abroad for Class 1–12, Matric, Intermediate, O and A Level, online Quran classes "
                   "and freelancing / IT skills courses, with a web and Android learning app.",
    "address": {"@type": "PostalAddress", "streetAddress": FACTS["street"], "addressLocality": FACTS["city"], "addressRegion": FACTS["region"], "addressCountry": FACTS["country"]},
    "areaServed": [{"@type": "City", "name": "Karachi"}, {"@type": "Country", "name": "Pakistan"}],
    "hasOfferCatalog": {"@type": "OfferCatalog", "name": "Tuition and courses", "itemListElement": [
        {"@type": "OfferCatalog", "name": "Tuition", "itemListElement": [{"@type": "Offer", "itemOffered": {"@type": "Service", "name": n}} for n in
            ["Home tuition in Karachi", "Online tuition", "Matric tuition", "Intermediate tuition", "O Level tuition", "A Level tuition"]]},
        {"@type": "OfferCatalog", "name": "Quran courses", "itemListElement": [{"@type": "Offer", "itemOffered": {"@type": "Service", "name": n}} for n in QURAN]},
        {"@type": "OfferCatalog", "name": "Freelancing and IT courses", "itemListElement": [{"@type": "Offer", "itemOffered": {"@type": "Service", "name": n}} for n in FREELANCE]}]},
    "knowsAbout": ["Home tuition", "Online tuition", "Matric", "Intermediate", "O Level", "A Level", "Quran education", "Freelancing skills"],
}

def esc(s): return html.escape(s, quote=True)

def faq_ld(faq): return {"@type": "FAQPage", "mainEntity": [
    {"@type": "Question", "name": q, "acceptedAnswer": {"@type": "Answer", "text": a}} for q, a in faq]}

def crumbs_ld(path, title): return {"@type": "BreadcrumbList", "itemListElement": [
    {"@type": "ListItem", "position": 1, "name": "Home", "item": SITE + "/"},
    {"@type": "ListItem", "position": 2, "name": title, "item": SITE + path}]}

def chips(items): return '<ul class="chips">' + "".join(f"<li>{esc(i)}</li>" for i in items) + "</ul>"

def faq_html(faq): return '<div class="faq">' + "".join(
    f"<details><summary>{esc(q)}</summary><p>{esc(a)}</p></details>" for q, a in faq) + "</div>"

NAV = [("/online-tuition/", "Online tuition"), ("/home-tuition-karachi/", "Home tuition in Karachi"),
       ("/quran-classes/", "Online Quran classes"), ("/freelancing-courses/", "Freelancing courses"),
       ("/about/", "About us"), ("/find-tutor", "Find a tutor"), ("/become-tutor", "Become a tutor"),
       ("/privacy/", "Privacy policy"), ("/delete-account/", "Delete your account")]

def footer():
    links = "".join(f'<li><a href="{u}">{esc(t)}</a></li>' for u, t in NAV)
    return f"""<footer class="site-foot">
  <div class="site-foot-in">
    <div><b>{FACTS['name']}</b><br>Home and online tuition · courses<br>
      📍 {FACTS['address']}<br>
      <a href="/find-tutor">Find a tutor</a> · <a href="/become-tutor">Become a tutor</a> · <a href="/">Sign in</a></div>
    <ul class="foot-links">{links}</ul>
  </div>
</footer>"""

def page(path, title, desc, h1, lead, body, faq, extra_ld=(), crumb=None, script=None, cta=True):
    url = SITE + path
    graph = [ORG, {"@type": "WebPage", "@id": url + "#webpage", "url": url, "name": title, "description": desc,
                   "inLanguage": "en-PK", "isPartOf": {"@id": SITE + "/#website"}, "about": {"@id": ORG_ID}, "dateModified": UPDATED},
             crumbs_ld(path, crumb or h1), faq_ld(faq), *extra_ld]
    ld = json.dumps({"@context": "https://schema.org", "@graph": graph}, ensure_ascii=False, indent=1).replace("</", "<\\/")
    return f"""<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<title>{esc(title)}</title>
<meta name="description" content="{esc(desc)}">
<meta name="robots" content="index, follow, max-image-preview:large">
<link rel="canonical" href="{url}">
<meta property="og:type" content="website">
<meta property="og:site_name" content="{FACTS['name']}">
<meta property="og:locale" content="en_PK">
<meta property="og:title" content="{esc(title)}">
<meta property="og:description" content="{esc(desc)}">
<meta property="og:url" content="{url}">
<meta property="og:image" content="{SITE}/assets/img/og-image.png">
<meta property="og:image:width" content="1200"><meta property="og:image:height" content="630">
<meta name="twitter:card" content="summary_large_image">
<meta name="theme-color" content="#4F46E5">
<link rel="icon" href="/assets/img/icon.svg" type="image/svg+xml">
<link rel="apple-touch-icon" href="/assets/img/apple-touch-icon.png">
<link rel="stylesheet" href="/assets/css/lfa.css?v={V}">
<!-- Google AdSense (public pages only, never inside the signed-in app) -->
<script async src="https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js?client=ca-pub-4274755747394899"
     crossorigin="anonymous"></script>
<script type="application/ld+json">
{ld}
</script>
</head>
<body class="info-page">
<header class="landing info-top">
  <span class="bubble" style="width:340px;height:340px;left:-120px;bottom:-200px"></span>
  <span class="bubble" style="width:200px;height:200px;right:6%;top:-80px"></span>
  <nav>
    <a class="brand" href="/" aria-label="{FACTS['name']} home"><img src="/assets/img/icon.svg" width="34" height="34" alt=""> <span class="brand-text">{FACTS['name']}</span></a>
    <div class="row">
      <a class="nav-link" href="/find-tutor">Find a tutor</a>
      <a class="nav-link" href="/become-tutor">Become a tutor</a>
      <button class="icon-btn" id="theme" title="Light / dark" aria-label="Switch light or dark mode" style="color:#fff"><svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><path d="M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z"/></svg></button>
    </div>
  </nav>
  <div class="info-hero">
    <p class="crumbs"><a href="/">Home</a> › {esc(crumb or h1)}</p>
    <h1>{h1}</h1>
    <p class="lead">{lead}</p>
    <div class="cta-row"><a class="btn light" href="/find-tutor">🔎 Find a tutor</a><a class="btn glass" href="/become-tutor">🧑‍🏫 Become a tutor</a></div>
  </div>
</header>
<main class="info-wrap">
{body}
<section class="info-sec" aria-labelledby="faq-h"><h2 id="faq-h">Frequently asked questions</h2>{faq_html(faq)}</section>
{CTA if cta else ''}
<p class="muted small">Last updated: {datetime.date.fromisoformat(UPDATED).strftime('%d %B %Y')}</p>
</main>
{footer()}
<script type="module" src="/assets/js/info.js?v={V}"></script>{f'{chr(10)}<script type="module" src="/assets/js/{script}?v={V}"></script>' if script else ''}
</body>
</html>
"""

CTA = """<section class="info-cta-pair">
  <div class="info-cta"><h2>Looking for a tutor?</h2><p>Home tuition in Karachi or online classes anywhere: tell us the class and subjects and we match a verified teacher within 24 hours. Requesting a tutor is free.</p>
    <div class="cta-row"><a class="btn light" href="/find-tutor">🔎 Find a tutor</a></div></div>
  <div class="info-cta alt"><h2>Are you a teacher?</h2><p>Teach home or online classes with Learn Fast Academy: we bring the students, you get a full teaching app and flexible timings.</p>
    <div class="cta-row"><a class="btn light" href="/become-tutor">🧑‍🏫 Become a tutor</a></div></div>
</section>"""

def sec(title, inner, id_=None):
    return f'<section class="info-sec"><h2>{title}</h2>{inner}</section>'

def cards(items): return '<div class="info-grid">' + "".join(
    f'<div class="info-card"><h3>{t}</h3><p>{d}</p></div>' for t, d in items) + "</div>"

HOW = cards([("1. Tell us what you need", "Fill the one-minute form with the class, subjects and whether you want home or online classes."),
             ("2. We match a teacher", "We call or WhatsApp you within 24 hours with a suitable, verified teacher."),
             ("3. Learn with the app", "Classes come with books, video lessons, homework, tests and progress in the Learn Fast app.")])
APP = sec("Everything in one learning app", "<p>Every student gets the Learn Fast Academy app on the web and on Android, with the same account:</p>" + chips(APP_FEATURES))

PAGES = {
 "/online-tuition/": dict(
  title="Online Tuition in Pakistan — Class 1–12, O & A Level | Learn Fast Academy",
  desc="Live online tuition classes for Class 1–12, Matric, Intermediate, O and A Level, with video lessons, homework, MCQ tests and progress tracking. Students across Pakistan and abroad.",
  crumb="Online tuition",
  h1="Online tuition classes for <em>every class</em>",
  lead="Live online classes with qualified teachers for KG to Class 12, Matric, Intermediate, O Level and A Level, for students anywhere in Pakistan or abroad. Join from a phone, tablet or computer.",
  body=sec("Classes we teach online", chips(CLASSES)) + sec("Subjects", chips(SUBJECTS)) +
       sec("How online classes work", cards([
         ("Live classes", "Your teacher runs live video classes that open straight in the browser or the Android app; no extra software to install."),
         ("Lessons between classes", "Books, notes and video lessons for each chapter stay in the app, so a missed topic can be revised any time."),
         ("Homework and tests", "Homework is submitted with the phone camera, and timed MCQ tests are marked instantly."),
         ("Progress for parents", "Attendance, test results and weak topics are recorded, so parents can see how their child is doing.")])) +
       APP + sec("How to start", HOW),
  faq=[("Who can join online tuition at Learn Fast Academy?", "Students from KG to Class 12, Matric (Class 9–10), Intermediate (Class 11–12), O Level and A Level, from anywhere in Pakistan or abroad."),
       ("What do I need for online classes?", "A phone, tablet or computer with internet. Live classes open in the browser or in the Learn Fast Academy Android app."),
       ("Can parents check progress?", "Yes. Attendance, homework, test results and progress are recorded in the app, and the academy can share reports with parents on WhatsApp."),
       ("How much does online tuition cost?", "Fees depend on the class, the subjects and the number of classes per week. Requesting a tutor is free, and we tell you the fee before classes start."),
       ("How quickly can classes start?", "After you send the form, we contact you within 24 hours with a matching teacher.")]),
 "/home-tuition-karachi/": dict(
  title="Home Tutors in Karachi — Home Tuition for All Classes | Learn Fast Academy",
  desc="Find a qualified home tutor in Karachi for Class 1–12, Matric, Intermediate, O and A Level. Verified teachers, progress reports for parents and a learning app. Reply within 24 hours.",
  crumb="Home tuition in Karachi",
  h1="Home tutors in <em>Karachi</em>",
  lead="Learn Fast Academy is based in Karachi. We send qualified, verified teachers to your home for KG to Class 12, Matric, Intermediate, O Level and A Level, and support every student with our learning app.",
  body=sec("Classes", chips(CLASSES)) + sec("Subjects for home tuition", chips(SUBJECTS + ["Quran and Arabic"])) +
       sec("Why families choose Learn Fast Academy", cards([
         ("Verified teachers", "Every teacher is checked and approved by the academy before teaching."),
         ("Home or online", "Choose a teacher at home in Karachi, online classes, or both."),
         ("More than a tutor", "Home tuition comes with books, video lessons, homework, tests and progress in the app."),
         ("Parents stay informed", "Attendance, results and fee records are kept, and reports can be shared with parents on WhatsApp.")])) +
       sec("Where we teach", "<p>We arrange home tutors across Karachi. Tell us your area in the request form and we match a teacher who can reach you. Students outside Karachi can join our <a href=\"/online-tuition/\">online classes</a>.</p>") +
       APP + sec("How to get a home tutor", HOW),
  faq=[("Do you provide home tutors in Karachi?", "Yes. Learn Fast Academy is based in Karachi and arranges home tutors for KG to Class 12, Matric, Intermediate, O Level and A Level across the city."),
       ("Which subjects can a home tutor teach?", "English, Mathematics, Physics, Chemistry, Biology, Computer Science, Urdu, Sindhi, Pakistan Studies, Islamiat, General Science, Social Studies, and Quran and Arabic."),
       ("How do I request a home tutor?", "Fill the short form on the Find a tutor page. We reply within 24 hours with a matching, verified teacher."),
       ("What are the home tuition fees in Karachi?", "Fees depend on the class, subjects, number of days per week and your area. Requesting a tutor is free and the fee is agreed before classes start."),
       ("I live outside Karachi. Can I still join?", "Yes, through live online classes, available anywhere in Pakistan and abroad.")]),
 "/quran-classes/": dict(
  title="Online Quran Classes — Nazra, Hifz, Tajweed & Arabic | Learn Fast Academy",
  desc="Online Quran classes for children and adults: Nazra Quran, Hifz-ul-Quran, Tajweed, Quran translation, Arabic and Islamic Studies, with live classes and progress tracking.",
  crumb="Online Quran classes",
  h1="Online <em>Quran</em> classes",
  lead="Learn to read, memorise and understand the Holy Quran with qualified teachers in live online classes, from home in Pakistan or abroad. Home classes are available in Karachi.",
  body=sec("Courses", cards([
         ("Nazra Quran", "Reading the Quran correctly, step by step, for beginners of every age."),
         ("Hifz-ul-Quran", "Memorisation with a daily plan, revision and regular checking by the teacher."),
         ("Tajweed", "Correct pronunciation and the rules of recitation."),
         ("Quran Translation", "Understanding the meaning of the Quran with translation."),
         ("Arabic", "Arabic language for understanding the Quran and everyday use."),
         ("Islamic Studies", "Islamic Studies and Islamiat, including school syllabus support.")])) +
       sec("How classes work", "<p>Classes are live online, or at home in Karachi. Attendance and progress are recorded in the Learn Fast Academy app, so parents can follow their child's lessons.</p>") +
       sec("How to start", HOW),
  faq=[("Do you offer online Quran classes?", "Yes: Nazra Quran, Hifz-ul-Quran, Tajweed, Quran translation, Arabic and Islamic Studies, in live online classes."),
       ("Can students abroad join?", "Yes. Online Quran classes are available to students in Pakistan and abroad."),
       ("Are Quran classes available at home in Karachi?", "Yes. Learn Fast Academy is based in Karachi and can arrange a teacher at home."),
       ("How do I book a Quran teacher?", "Fill the Find a tutor form and choose the Quran subject. We reply within 24 hours.")]),
 "/freelancing-courses/": dict(
  title="Freelancing & IT Skills Courses Online in Pakistan | Learn Fast Academy",
  desc="Online freelancing and IT courses: graphic design, web and WordPress development, Android apps, video editing, AI tools, digital marketing, SEO, e-commerce and virtual assistance.",
  crumb="Freelancing courses",
  h1="Freelancing and <em>IT skills</em> courses",
  lead="Practical online courses that help students and young professionals earn online: design, development, video, AI tools, marketing and e-commerce, taught live with video lessons and tasks in our app.",
  body=sec("Courses", chips(FREELANCE)) +
       sec("How the courses work", cards([
         ("Live classes and video lessons", "Teachers teach live online and add video lessons and material in the app for revision."),
         ("Practical tasks", "Each course includes tasks and tests to practise the skill, not only theory."),
         ("Join from anywhere", "Courses are online, for students anywhere in Pakistan and abroad."),
         ("Simple enrolment", "Create a free account, choose a course in the app or on the website, and enrol.")])) +
       sec("Who are these courses for?", "<p>Students after Matric or Intermediate, university students, job seekers and anyone who wants to start freelancing or build a digital skill. When you sign up as a student you can choose only freelancing courses; school class and subjects are then optional.</p>"),
  faq=[("Which freelancing courses does Learn Fast Academy offer?", ", ".join(FREELANCE) + "."),
       ("Are the freelancing courses online?", "Yes. All freelancing and IT courses are taught online with live classes and video lessons in the Learn Fast Academy app."),
       ("Do I need to be a school student to join?", "No. Anyone can sign up; choosing a school class and subjects is optional when you pick freelancing courses."),
       ("How do I enrol?", "Create a free account at learnfastacademy.site, open Paid Courses or Freelancing & Skills, and enrol in a course.")]),
 "/about/": dict(
  title="About Learn Fast Academy — Karachi Home & Online Tuition Platform",
  desc="Learn Fast Academy is a Karachi-based tuition academy and online learning platform for home tutors, live online classes, Quran classes and freelancing courses, with a web and Android app.",
  crumb="About us",
  h1="About <em>Learn Fast Academy</em>",
  lead="A Karachi-based tuition academy that is also an online learning platform: home tutors in Karachi, live online classes for students across Pakistan and abroad, and one app that keeps students, teachers and parents together.",
  body=sec("What we do", cards([
         ("Home tuition in Karachi", "<a href=\"/home-tuition-karachi/\">Qualified home tutors</a> for KG to Class 12, Matric, Intermediate, O and A Level."),
         ("Online tuition", "<a href=\"/online-tuition/\">Live online classes</a> for students anywhere in Pakistan or abroad."),
         ("Quran education", "<a href=\"/quran-classes/\">Nazra, Hifz, Tajweed, translation and Arabic</a> online or at home."),
         ("Freelancing and IT skills", "<a href=\"/freelancing-courses/\">Practical courses</a> in design, development, AI tools, marketing and e-commerce.")])) +
       APP +
       sec("For teachers", "<p>Teachers can <a href=\"/become-tutor\">become a tutor with Learn Fast Academy</a> to get students for home or online classes, and use the app to manage classes, lessons, homework, tests, attendance and fees.</p>") +
       sec("Where to find us", f"<p>📍 {FACTS['address']}<br>Website: <a href=\"/\">learnfastacademy.site</a><br>For tuition use <a href=\"/find-tutor\">Find a tutor</a>; to teach with us use <a href=\"/become-tutor\">Become a tutor</a>.</p>"),
  faq=[("What is Learn Fast Academy?", "A Karachi-based tuition academy and online learning platform offering home tutors in Karachi, live online classes, Quran classes and freelancing courses, with a web and Android learning app."),
       ("Where is Learn Fast Academy based?", "Shahrah-e-Faisal, Karachi, Pakistan. Online classes and courses are available everywhere."),
       ("How can I contact Learn Fast Academy?", "Use the Find a tutor form on learnfastacademy.site for tuition, or the Become a tutor form to teach with us. The academy is on Shahrah-e-Faisal, Karachi."),
       ("Is there a mobile app?", "Yes. The Learn Fast Academy Android app uses the same account as the website.")]),

 # ---------------------------------------------------------------- v2.5 Google Play: privacy policy and account deletion
 "/privacy/": dict(
  title="Privacy Policy — Learn Fast Academy",
  desc="How Learn Fast Academy collects, uses, shares and protects information in its website and Android app, and how to see, change or delete your data.",
  crumb="Privacy policy", cta=False,
  h1="Privacy <em>policy</em>",
  lead="This policy explains what information the Learn Fast Academy website and Android app collect, why, who can see it, and how you can see, change or delete it. Effective 16 December 2026.",
  body=sec("Who we are", f"<p>Learn Fast Academy (Shahrah-e-Faisal, Karachi, Pakistan) runs learnfastacademy.site and the Learn Fast Academy Android app for home and online tuition and courses. Questions about privacy or your account: <a href=\"mailto:{FACTS['email']}\">{FACTS['email']}</a>.</p>") +
       sec("Information we collect", """<ul>
<li><b>Account details you give us:</b> name, father's name (students), mobile and WhatsApp number, email (optional), username, password (stored only in a scrambled form), date of birth and gender (optional), area, class, school, subjects, timing, and freelancing courses of interest. Teachers also give their qualification, experience, skills and a short introduction.</li>
<li><b>Parent or guardian details (students):</b> name, mobile and WhatsApp number, used for fees, attendance and progress updates.</li>
<li><b>Learning records:</b> classes, homework photos and files you upload, test answers and results, attendance, video watching progress, questions and discussion-room messages.</li>
<li><b>Fees and payments:</b> fee invoices, payment method, transaction ID, amount, date and the payment screenshot you upload. We do not collect card numbers; payments are made through JazzCash, Easypaisa or bank transfer. In the Google Play app, paid courses are bought with Google Play: Google handles the payment under its own terms and tells us only the order number and which course was bought.</li>
<li><b>Profile photo</b> if you add one.</li>
<li><b>Technical information:</b> app version, and the network address (IP) of requests in server logs, used for security and to stop abuse. We do not collect your location.</li>
</ul>""") +
       sec("How we use it", "<ul><li>To run your classes and courses: lessons, homework, tests, attendance, results and certificates of progress.</li><li>To manage fees and verify payments.</li><li>To send in-app and phone notifications about your classes, and progress or fee updates to parents.</li><li>To keep accounts secure and stop misuse.</li></ul><p>We do not sell personal information and we do not show advertising inside the app or the signed-in classroom.</p>") +
       sec("Camera, microphone and notifications", "<p>The app asks for the <b>camera</b> only when you photograph homework or join a live class, the <b>microphone</b> only for live classes, and <b>notifications</b> to tell you about classes and updates. You can refuse or change these in your phone's settings.</p>") +
       sec("Who can see your information", """<ul>
<li><b>Your teachers and the academy admin</b> see the records needed to teach and manage your classes. Payment screenshots are visible only to you and the academy admins.</li>
<li><b>Classmates</b> see your name (or a nickname you choose) on scoreboards and your messages in the class discussion room.</li>
<li><b>Service providers</b> that run parts of the service for us: Hostinger (website, database and file hosting) and 8x8 Jitsi as a Service (live video classes — audio and video pass through it only during a live class).</li>
<li><b>Google Play:</b> when you buy a course in the Google Play app, Google processes the payment; we receive the order number to unlock the course.</li>
<li><b>WhatsApp:</b> when the academy sends a report or invoice to a parent, it opens WhatsApp on the admin's phone with the message; WhatsApp's own policy then applies.</li>
<li><b>Google:</b> the public pages of our website (not the app or the signed-in classroom) use Google AdSense and Google Search tools, which may use cookies under Google's policies.</li>
<li>We share information with authorities only when the law requires it.</li></ul>""") +
       sec("Children", "<p>Many of our students are school children. Student accounts are created by the academy or by the student with a parent or guardian's mobile number, and parents receive progress and fee updates. Parents can ask to see, correct or delete their child's information at any time using the contact below or the account deletion page.</p>") +
       sec("Keeping and deleting information", """<p>We keep your information while your account is open. You can delete your account at any time:</p>
<ul><li>In the app: <b>More → Settings → Delete my account</b>.</li><li>On the website: sign in, open <b>Settings → Delete my account</b>.</li>
<li>If you cannot sign in: use the form on our <a href=\"/delete-account/\">account deletion page</a>.</li></ul>
<p>Deleting an account removes your profile, photo, homework, test results, attendance, messages and uploaded files. For the academy's financial records, fee invoices and payment amounts are kept without your name, phone number, notes or payment screenshots. A teacher's lessons and tests stay with the academy.</p>""") +
       sec("Security", "<p>All connections use HTTPS. Passwords are stored scrambled, private files need a signed-in account, and keys for outside services are stored encrypted. No system is perfectly secure, so please keep your password private.</p>") +
       sec("Changes and contact", f"<p>If we change this policy we will update this page and the date above. Contact: Learn Fast Academy, Shahrah-e-Faisal, Karachi, Pakistan · <a href=\"mailto:{FACTS['email']}\">{FACTS['email']}</a>.</p>"),
  faq=[("Do you sell my data?", "No. Learn Fast Academy does not sell personal information and does not show ads inside the app."),
       ("How do I delete my account?", "In the app open More → Settings → Delete my account, or on the website sign in and open Settings → Delete my account. If you cannot sign in, use the form at learnfastacademy.site/delete-account."),
       ("Who can see my payment screenshots?", "Only you and the academy admins.")]),
 "/delete-account/": dict(
  title="Delete your Learn Fast Academy account",
  desc="How to delete your Learn Fast Academy account and data from the app or website, what is deleted and kept, and a request form if you cannot sign in.",
  crumb="Delete your account", cta=False, script="deleteacct.js",
  h1="Delete your <em>account</em>",
  lead="You can delete your Learn Fast Academy account and personal data at any time, yourself, in the app or on the website. If you cannot sign in, send us the form below.",
  body=sec("Delete it yourself (fastest)", cards([
         ("In the Android app", "Open <b>More → Settings → Delete my account</b>, enter your password and type DELETE. It happens at once."),
         ("On the website", "Sign in at learnfastacademy.site, open <b>Settings → Delete my account</b>, enter your password and type DELETE.")])) +
       sec("What is deleted, and what is kept", "<p><b>Deleted:</b> your profile and contact details, profile photo, homework and uploaded files, test results, attendance, discussion messages, notifications and sign-in.</p><p><b>Kept without your name:</b> fee invoices and payment amounts, which the academy needs for its accounts (your name, phone number, notes and payment screenshots are removed). For teachers, the lessons and tests you made stay with the academy.</p>") +
       sec("Can't sign in? Ask us to delete it", f"""<form class="card stack" id="delreq" novalidate>
<label class="field"><span>Your name <b class="req">*</b></span><input class="input" name="name" required maxlength="120" autocomplete="name"></label>
<label class="field"><span>Mobile number on the account <b class="req">*</b></span><input class="input" name="phone" type="tel" inputmode="tel" required placeholder="0300 1234567"></label>
<label class="field"><span>Anything we should know? (optional)</span><textarea class="input" name="note" rows="3" maxlength="500"></textarea></label>
<div class="form-err"></div><div><button class="btn danger">Send deletion request</button></div>
<p class="small muted" style="margin:0">We check the request and delete the account within 7 days. You can also email <a href=\"mailto:{FACTS['email']}\">{FACTS['email']}</a>.</p></form>"""),
  faq=[("How long does deletion take?", "Deleting it yourself in the app or on the website is immediate. A request sent with this form is completed within 7 days."),
       ("Can I get my account back after deleting it?", "No. Deletion cannot be undone; you can create a new account later.")]),
}

def build():
    for path, p in PAGES.items():
        d = os.path.join(ROOT, path.strip("/")); os.makedirs(d, exist_ok=True)
        open(os.path.join(d, "index.html"), "w", encoding="utf-8").write(
            page(path, p["title"], p["desc"], p["h1"], p["lead"], p["body"], p["faq"], p.get("ld", ()), p.get("crumb"), p.get("script"), p.get("cta", True)))
    urls = ["/", *PAGES.keys(), "/find-tutor", "/become-tutor"]
    sm = '<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n' + "".join(
        f"  <url><loc>{SITE}{u}</loc><lastmod>{UPDATED}</lastmod><changefreq>{'weekly' if u == '/' else 'monthly'}</changefreq><priority>{'1.0' if u == '/' else '0.8'}</priority></url>\n"
        for u in urls) + "</urlset>\n"
    open(os.path.join(ROOT, "sitemap.xml"), "w").write(sm)
    print("built", len(PAGES), "pages + sitemap.xml")

if __name__ == "__main__":
    build()

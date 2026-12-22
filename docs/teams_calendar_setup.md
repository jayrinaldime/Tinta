# Microsoft Teams Calendar Setup (for MemoInk E-Ink Dashboard)

Microsoft Teams stores its calendar in **Outlook / Microsoft 365**, so you configure sharing through Outlook on the web or macOS Calendar—not inside the Teams app itself.

Try **Option 1** first. If your company's IT policy blocks it, move to **Option 2**.

---

## Option 1 (Recommended): Publish a Private `.ics` Link

1. Open **Outlook on the web** in your browser: `https://outlook.office.com` (sign in with your work Microsoft Teams account).
2. Click the **Settings** gear icon in the top-right corner.
3. Go to **Calendar** → **Shared calendars**.
4. Scroll to **Publish a calendar**.
5. Under **Select a calendar**, pick your main calendar (usually **Calendar**).
6. Under **Select permissions**, choose:
   - **Can view all details** — shows meeting titles and times (best for a personal desk card).
   - **Can view when I'm busy** — shows only Busy / Free time blocks (safer if you prefer not to expose meeting titles).
7. Click **Publish**.
8. Copy the generated **ICS** link (ends in `.ics`).

> **Keep this link private.** Anyone with the URL can read your calendar at that permission level. When we wire up the script, store it in your gitignored `.env` file (e.g. `TEAMS_ICS_URL=...`), never in code or git.

### If "Publish a calendar" is missing or disabled
Your company's Microsoft 365 admin has disabled external calendar publishing. Skip to **Option 2**.

---

## Option 2: Sync Your Work Calendar to macOS Calendar

If your organization allows adding your Microsoft 365 account to Apple's Calendar app, a local script on your Mac can read today's events directly with no API keys or published URLs.

1. Open **System Settings** on your Mac.
2. Go to **Internet Accounts** → **Add Account...** → **Microsoft Exchange**.
3. Sign in with your work Microsoft Teams email and complete MFA if prompted.
4. When asked which apps to sync, turn **Calendars** ON (you can turn Mail, Contacts, Reminders, and Notes OFF if you only want the calendar).
5. Click **Done**.
6. Open the built-in **Calendar** app and wait a minute to confirm your Teams meetings appear.

### If Microsoft Exchange sign-in is blocked
Your IT policy may restrict Apple's native Exchange client. Check **Option 3**.

---

## Option 3: Microsoft Graph API (Admin Approval Usually Required)

If both `.ics` publishing and macOS Exchange sync are blocked:

1. Ask IT whether they allow personal/internal **Microsoft Entra ID** app registrations with the delegated `Calendars.Read` permission.
2. Alternatively, check if **Power Automate** is enabled in your Microsoft 365 license—you can export today's events on a schedule (e.g. every morning) to a file or webhook you control.

---

## Quick Checklist Before We Build the Script

Let me know which option worked for you (do **not** paste your actual `.ics` URL in chat):

- [ ] **Option 1 works** — I have a private `.ics` URL ready to put in `.env`
- [ ] **Option 2 works** — My Teams meetings appear in macOS Calendar.app
- [ ] **Both blocked** — Need to check Graph API / Power Automate or use a local task list instead

Also tell me which layout you prefer:
- **Portrait (`552×768`)** or **Landscape (`768×552`)**
- What you want shown (e.g. today's date, next 3–5 meetings, free/busy status, top tasks, battery %)

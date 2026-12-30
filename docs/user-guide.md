# FOCUS GUARD user guide

[Français](guide-utilisation.fr.md)

No technical knowledge is needed. Names in quotes are the app's buttons.

**There is no official release yet.** The app is being tested.

At the bottom of the screen are five buttons: “Home”, “Protection”, “Focus”, “Progress” and “Settings”.

<img src="images/en/home.png" width="270" alt="Home screen with a running session and today's focus time">

## Install and update

You need a phone with Android 8 or later. As no official version is published, you install a file ending in “apk” that you built from the source code yourself, or received from someone you trust.

1. Copy the file to the phone, then tap it.
2. Android asks to allow installing from this source: allow it, then go back.
3. Tap “Install”, then “Open”.
4. A short introduction appears. Tap “Next”, or “Skip”.

**Updating:** install the new file the same way, without uninstalling. Your sessions and lists are kept. If Android refuses (“App not installed”), the new file isn't signed like the old one: only uninstall after checking where it comes from, because uninstalling erases your data.

<img src="images/en/welcome.png" width="270" alt="First page of the introduction, with the Next and Skip buttons">

## Your first focus session

1. Tap “Focus”.
2. Choose how long with the plus and minus buttons.
3. Tap “Start”.
4. The first time, the app may offer to tell you when it ends: “Allow” or “Not now”.

During the session, “Pause” stops the clock, “Resume” starts it again, and “End session” stops it. At the end, a “Session finished” notification appears, even with the screen off. “New session” prepares another one.

After the phone restarts, the session comes back paused. Tap “Resume”.

<img src="images/en/session.png" width="270" alt="A running focus session, with the Pause and End session buttons">

## Follow your progress

Tap “Progress”. It shows the time of the last 7 days and the list of your sessions.

**Daily goal:** tap “Set a goal”, choose the time, then “Save”. “Change goal” changes it; in the same window, “Remove” deletes it. The goal is optional and there is no streak to lose.

**Deleting history:** “Delete” under a session erases that one; “Delete all history” erases everything. The app asks you to confirm, and it can't be undone.

<img src="images/en/progress.png" width="270" alt="Progress over the last 7 days and the daily goal">

## SOS: take a pause

<img src="images/en/sos.png" width="270" alt="The SOS pause, with the breathing circle and the Stop button">

The **SOS: take a pause** button stays at the bottom of the home screen. One tap opens the pause and the breathing starts: breathe in while the circle grows (4 seconds), breathe out while it shrinks (6 seconds). If animations are removed in Android's settings, the circle stays still and the seconds are written.

Below are a message, a few ideas of things to do, **Start again** after a hard moment (without blame), a button to start a focus session, and an optional note about what you feel. Notes stay on this device; erase one or all of them whenever you like.

**Stop the pause**, or Android's back button, leaves at any moment. Someone close to you or a health professional can help. In immediate danger, contact your country's emergency services. FOCUS GUARD is not medical care.

## Commitments

A commitment is something you want to do each day, in your own words. On the home screen, tap **Open my commitments**, write one and tap **Add**. Each day, note it **Kept** or **Hard moment**; tap the same answer again to take it back. You can edit or remove a commitment.

The screen shows the last 7 and 30 days: how many were kept out of those you noted. There is no streak to lose, and a day without an answer is not a failure.

<img src="images/en/commitments.png" width="270" alt="A commitment noted as kept, with the progress over 7 and 30 days">

**Daily reminder** is off until you turn it on. It sends one calm notification a day, only if something is not noted yet. It may be a few minutes late. After your phone restarts, it comes back the next time you open FOCUS GUARD.

## App reminders

On the home screen, tap **Open app reminders**. Turn **Reminders on**: the app explains why it needs usage access, then **Grant usage access** opens Android's settings, where you allow FOCUS GUARD. Tap **Add an app**, choose how long a day, and if you like, between which hours.

<img src="images/en/reminders.png" width="270" alt="App reminders turned on, with a rule for one app">

You get one calm reminder a day for each app, while it is open. Nothing is blocked. Calls, messages, settings and FOCUS GUARD are never concerned. A notification stays while the app watches. Turn the switch off to stop.

After your phone restarts, reminders come back the next time you open FOCUS GUARD. On some phones, such as Xiaomi, set the battery saver of FOCUS GUARD to “No restrictions”, or reminders may be missed.

## Turn protection on

Protection refuses the addresses of the sites you list.

1. Tap “Protection”, then “Turn on”.
2. The app explains what happens next. Tap “Continue”.
3. Android asks to allow a VPN connection: tap “OK”.
4. Wait for “Protection is active”. The app really checks that a witness site is refused before saying so.

**What this VPN is:** it stays inside your phone and goes through no server of ours. Only requests for the address of a site pass through it. Android allows one VPN at a time: turning protection on disconnects another VPN.

A small key or shield at the top of the screen shows that a VPN is running. That is normal.

<img src="images/en/consent.png" width="270" alt="Explanation shown before Android asks, with the Continue button">

## Block a site and add an exception

1. On the “Protection” screen, scroll to “Blocked sites”.
2. Tap “Site to block” and type the address, for example `example.com`.
3. Tap “Block this site”. Subdomains are blocked too.

To unblock, tap “Remove” next to the site.

**Exception:** to keep part of a blocked site reachable, type it in “Site to allow” and tap “Add an exception”. Careful: a leading “www.” is ignored, so allowing `www.example.com` unblocks all of `example.com`.

A change can take a few minutes to apply. A site visited just before being blocked may stay reachable: turn protection off and on, and reopen the browser.

<img src="images/en/sites.png" width="270" alt="List of blocked sites with example.com, and the exceptions">

## Adult list and imported list

Further down the “Protection” screen:

- “Adult sites”: tap the switch. The list is already in the app, nothing is downloaded. It doesn't know every site.
- “Your own list”: “Import a file” picks a text file with one site per line. “Remove the imported list” takes it away.

If a site is refused by mistake, add an exception.

<img src="images/en/adult.png" width="270" alt="Cards for the adult list and for importing a list">

## Change the language

Tap “Settings”, then, under “Language”, choose “Français”, “English” or “Same as device”.

<img src="images/en/settings.png" width="270" alt="Settings with the language choice and privacy">

## Turn everything off and uninstall

1. On “Protection”, tap “Turn off”. The protection notification offers “Turn off” too.
2. If you had turned on Android's always-on VPN, tap “VPN settings”, then FOCUS GUARD, and turn it off.
3. To uninstall: press and hold the app's icon, then “Uninstall”. Your sessions and lists are then erased.

<img src="images/en/off.png" width="270" alt="Protection off, with the Turn on button">

## Common problems

The “Protection” screen holds a “Diagnosis”. “Copy this summary” copies a state with no site name in it, useful when asking for help.

**I get no notification.** In Android's settings, open Apps, then FOCUS GUARD, then Notifications, and allow them.

**Protection has stopped.** Open “Protection” and tap “Turn on” or “Try again”. If the filter stops answering, the app pauses it to give you the Internet back and tells you once. It tries again after 30 seconds, 2 minutes and 10 minutes, then stays off until you tap “Turn on”. A network cut of a couple of minutes can sometimes cause this pause.

**“Waiting for a network”.** Your connection is too weak or down. Protection stays on and carries on by itself.

**“Private DNS is in the way”.** Tap “Network settings”, then Private DNS, and choose Automatic.

**“Protection was replaced”.** Another VPN is active. Stop it, then tap “Try again”.

**Protection often stops, or does not come back.** Some makers close apps to save battery. Menu names change with the model and version:

- Xiaomi, Redmi, Poco: in the app's information page, allow autostart, and under Battery saver choose “No restrictions”.
- Samsung: Settings, Battery, Background usage limits, then add FOCUS GUARD to the never sleeping apps.
- Huawei: Settings, Battery, App launch, then manage FOCUS GUARD manually and turn on all three choices.
- OnePlus, Oppo, Realme: in the app's battery settings, allow background activity and auto-launch.

[dontkillmyapp.com](https://dontkillmyapp.com) covers more models.

<img src="images/en/diagnosis.png" width="270" alt="Protection diagnosis and the button that copies the summary">

## What the app can't do

- It doesn't block apps, only the addresses of sites.
- An app or browser with its own encrypted DNS, an address already known or another VPN gets around the filter.
- You can always turn it off or uninstall it: that is on purpose.
- No filter is perfect.
- It is not a medical treatment and doesn't replace professional support.

<img src="images/en/protection.png" width="270" alt="Protection active, with the witness site check">

## Privacy

No account, no ads, no tracking, and no server of ours. Your sessions and lists stay on your phone. No site you visit is logged. Requests for addresses you haven't blocked go to your network's usual DNS servers, as without the app. Details in [data and privacy](privacy/data.md).

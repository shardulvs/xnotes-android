# xnotes privacy policy

This is a personal fork of [xnotes](https://github.com/shardulvs/xnotes-android), and this
policy describes the fork. Upstream xnotes asks for no network access at all; this fork adds
optional Google Drive sync, and that is the only difference that matters here.

The fork has no account of its own, no ads, no analytics and no tracking, and no server behind
it. Its developer collects no data from it and never sees your notes.

**Your notes** stay in the folder you choose on your device. xnotes reads and writes only
there, and with Drive sync never connected, nothing in the app opens a network connection.

**Microphone.** xnotes uses the microphone only while you record, and the recording is saved
inside your note. If you sync that note, the recording travels with it, because it is part of
the same file.

**Google Drive sync (optional).** If you connect a Google account in Preferences, xnotes
copies the notes folder you chose — notes with their recordings inside them, canvases, PDFs,
and the colours, pins, templates and trash kept beside them — into a folder of its own in your
Google Drive (called `XNotes` when it is first made), and brings back changes made on your
other devices. The first sync of a folder is one you ask for; after that, unless you turn
automatic sync off in Preferences, it also syncs on its own — after editing settles, when the
app comes to the front, and every few hours in the background where the system allows it,
on Wi-Fi only if you ask for that. An automatic sync never carries out a deletion of most of
the library: it stops and leaves the question in Preferences. Nothing goes anywhere but your
own Drive, and with no account connected nothing travels at all.

It asks Google for one permission, `drive.file`: access only to the files this app creates. It
cannot see anything else in your Drive, including files you put into that folder yourself in
Drive's web UI. Google, of course, holds whatever you sync there, under Google's terms rather
than this policy.

What is kept on the device is the Google account's email address, which folder in Drive the
library syncs into, and a ledger of file names, hashes and Drive file ids so the next sync can
tell what changed. No password is ever asked for, no access token is stored — one is requested
from Google Play services for each sync and held in memory for that sync — and there is no
refresh token or client secret, because there is no server to hold one. Your device's model
name appears in one place only: the file name of a conflict copy, so that two versions of a
note can be told apart. Deletions in Drive go to Drive's trash rather than being erased, so
they stay restorable there for as long as Google keeps them.

Disconnecting in Preferences hands the permission back to Google and forgets the account on
this device; everything in Drive stays in Drive, yours to keep or delete, and the permission
can also be taken back at any time in your Google account. Drive sync needs Google Play
services, which is Google's proprietary software; without it the rest of the app is unchanged.

xnotes' use of information received from Google APIs adheres to the Google API Services User
Data Policy, including the Limited Use requirements.

Questions: https://github.com/yuki771555/xnotes-android/issues

Last updated: 11 December 2026

# Basic behaviour: the test a release waits for

Set by the owner on 2026-12-28. A release goes out when the build that is to be released does these eight things on
the owner's phone, each tried once. Nothing else on a phone holds a release back: the long list in
[`DEVICE_CHECKS.md`](DEVICE_CHECKS.md) is for looking closer at what a change touched.

The build is a nightly, which is the release build signed with the release key, installed over the nightly before
it. A phone that has the app from the store cannot take a nightly, nor the other way round (their keys differ), so
the update is tried from nightly to nightly.

1. **Update.** The build installs over the one before, opens, and the photos, their edits and their stars are as
   they were.
2. **Import.** With the camera on USB, what is new comes in and what came before does not come again.
3. **Viewing.** A JPEG, a raw file and a video open, and swiping goes from one to the next.
4. **Editing.** Change a photo and save it: opened again it is the picture that was previewed, and the original can
   be had back.
5. **Deleting.** A photo of the library goes to the trash and comes back from it. A photo of another app goes
   there too, after the phone's question, and comes back from it with its edit.
6. **Backup.** *Back up…* makes a file, and *Restore…* of that file finds every photo in its summary (then
   *Cancel*).
7. **Sharing.** A photo goes to another app.
8. **None of this closes the app.**

## What is in it and what is not

- **A new feature** is in it with its main path, done once: it does what it is for. Its corners are not.
- **Not in it, noted and never holding a release back:** how fast or smooth something feels; how well a file gets
  on with another app (Lightroom, a gallery); anything a test on the JVM already shows; anything that needs a card
  (few phones have a slot for one).
- **What comes from outside the app** is not in it either: a card taken out part way, another app changing files in
  a folder the app writes to, a provider that fails. There it is enough that the app has a way back and that this
  way works, which its tests show; a person who goes on regardless in such a state has that to answer for
  themselves. What the app does wrong by itself is a defect wherever it shows. (The same rule for rating review
  findings is in [`REVIEW_GUIDE.md`](REVIEW_GUIDE.md).)

Anything wrong in one of the eight: `adb logcat -d > log.txt` straight afterwards, and tell what was tapped. To read
the phone's log from the computer meanwhile (USB debugging on):

```bash
adb logcat -c; adb logcat -v time SubjectMask:V GpuTone:V GpuDetail:V Graphics:V RawDevelop:V EditSave:V CameraSync:V AndroidRuntime:E '*:S'
```

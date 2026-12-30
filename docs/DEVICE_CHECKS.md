# Checks that need a real phone

Everything here passes on the JVM (Robolectric), but only a phone can say how it feels, looks and
performs. Tick them off as they are tried; add what a try turns up. Last updated 2026-12-28.

**None of this holds a release back** (the owner, 2026-12-28): a release waits for the eight things of basic
behaviour in [`SMOKE_TEST.md`](SMOKE_TEST.md) and nothing else. This list is for looking closer at what a change
touched. The checks that need a card are for whoever has a phone with a slot, and those that try what happens when
something outside the app fails (a card taken out, another app's files) are worth a look only where no JVM test
shows the way back working.

The sections run in the order of a pass on the phone after a nightly is installed: install or upgrade, import,
library, editor (masks, HDR and phone raw files included), backup and restore, location and the map, sharing, then
settings and screens. Each check says what to do, then what should happen. The short pass that a release waits
for is [`SMOKE_TEST.md`](SMOKE_TEST.md); this is the long list behind it.

**New** marks a check of something no nightly up to `nightly-20261022-219` had: it comes with the next nightly
(the first since pull requests #13 and #17 to #29).

The command that reads the phone's log while going through is at the end of `SMOKE_TEST.md`.

A nightly is a release build signed with the release key. The tests that run on a phone (`*OnDeviceTest`) and
`adb shell run-as` need the debug build from the computer. That is another app, "Latent Debug"
(`com.latentimage.latent.debug`), with its own database and its own library folder, `DCIM/Latent Debug`: it installs
beside the nightly and leaves the nightly's photos and data alone. Those checks are together at the end, under "With
a build from the computer".

## Codex device results

- **2026-10-27, S24 Ultra (SM-S928N), Android 17/API 37**, Debug main `674ed61`:
  [release validation report](device-results/2026-10-27-s24-release.md). **14 instrumentation tests passed,
  no failures/skips**. Tone/detail and picker GPU parity, subject GPU/CPU, ZV-E10 RAW/JPEG editing/export,
  thumbnails and real-video preparation checked. Sky CPU works; sky GPU compilation fails on unsupported
  operators, so its GPU parity is unverified. Light-theme bars, picker Cancel/retained hue and selection More
  checked through on-device UI. This does not complete all detailed boxes below. The owner then judged the colour on the S24's screen
  fine (2026-10-27).

## Owner-reported results

- **2026-12-28, the owner's phone**, `nightly-20261226-633` (`main` at `c37d9c5`, with pull requests #70 to #77):
  vignette midpoint and feather, grain size and sharpening masking are fine (no rings); the Lightroom presets are
  fine; the editor features of #70 to #75 (white balance from the photo, split compare, the curve's histogram, crop
  ratios and flips, the mask overlay) are fine; Compare with five to twelve photos is fine but **raw files load
  slowly** in it (changed since: see Compare under "Viewing"). Deleting another app's photo works, with the system's question; the photo is then in Samsung
  Gallery's trash and **not in Latent's, where the owner expects it too** (changed since: see "Photos on this
  phone"). Not tried: the update
  (the phone has the app from the store, which a nightly cannot install over), the automatic backups (the owner
  does not count them among what needs a phone) and everything with a card. The boxes below are not ticked from this.

- **2026-10-23, SC-57G**, `latent-0.1.0-nightly.20261023-347-arm64-v8a`: the owner reviewed the
  [33-item summary](device-results/2026-10-23-sc-57g.md): **27 working, 1 failed, 5 unverified**.
  Import duplicate prevention/comparison (item 5) failed: the same image keeps being fetched from the same folder.
  Disconnect/space-failure handling, LUT/preset import, and backup/restore/cancellation remain unverified.
  This report covers the summary's stated scope; the detailed subcases and instrumented checks below are not all
  marked complete from it. The failure's cause and independent reproduction are not yet established.
- **2026-10-23, later the same day**, the owner: item 5 was a version mismatch (the import works on the right build);
  item 26 (backup, and restoring it on the same phone) and item 28 (cancelling a restore) work; the LUT import with
  the test files of `latent-lut-preset-test` (a warm, a mono, a 65-point and an identity cube; a 1D, a short and a
  non-LUT file refused) works, and so do the Lightroom presets of the same set. Item 27 (restoring on
  another phone) waits: the owner judges it rare. The detailed subcases below are still not ticked from these.

## 1. Install or upgrade

- [ ] **New.** The nightly's release page (the repository's Releases, opened in the phone's browser, no login) has the
      APK and its `.sha256`: the first nightly built in a read-only job and published by a job of its own. On a
      computer, `shasum -a 256 -c <file>.sha256` says OK. If no nightly came out, the Actions tab shows which job
      failed.
- [ ] On a phone that already has a `com.latentimage.latent` nightly: the new one installs over it, and the library,
      albums and edits are as before, nothing lost. "About Latent" in the library menu shows this build's version
      (`0.1.0-nightly.<date>`); both of its links open in the browser.
- [ ] The move from `com.byeonggon.latent` to `com.latentimage.latent` (RELEASES.md, "Reinstalling a phone"): the new
      app installs beside the old one, takes `DCIM/Latent` again and its restore finds every photo; once the old app is
      uninstalled, every file in `DCIM/Latent` is still there and the new app can still edit, rate, geotag and delete
      the photos the old one made. A JPEG the old app edited: the new one shows it as edited, its editor starts from the
      original (not from the edited picture), a new edit saves, and "Remove edit" gives the original back. In a file
      manager, nothing named `…-copying.…` or `…-copied.…` is left in `DCIM/Latent/.originals`.
- [ ] First run of a fresh install (S24 Ultra, with the library folder there): the setup card says "사진 보관함 설정" and
      asks for photo access, then the folder.
- [ ] "폴더 선택" opens the picker on `DCIM/Latent`; "이 폴더 사용" is accepted, and a wrong folder is refused with a
      message.
- [ ] Every file in `DCIM/Latent` is listed, raw and JPEG stacked (140 files, 70 shots, on 2026-10-15; count them in a
      file manager first). Those with a kept original in `.originals` show as edited and can be put back.
- [ ] Nothing was lost: the same number of files in `DCIM/Latent` before and after (210 on 2026-10-15).
- [ ] Same on the S26: a fresh install, no photos, first-run card, then a sync.
- [ ] The nightly is the R8 build: going through all of the checks below, no screen crashes and no class is missing
      (the S24 launch showed none; the screens themselves were not driven). R8's rules keep LiteRT's classes: "+ Subject"
      and "+ Sky" work (a missing class would show as a crash or "cannot run" in logcat).
- [ ] APK size: the release APK went from 5.5 to 38.7 MB with all ABIs (the subject's model and LiteRT), to 20.3 MB
      once every build carried 64-bit ARM only (`nightly-20261022-213`), and grows by about the sky model's 19.5 MB
      (stored uncompressed) from the next nightly on: about 40 MB. Check what Play reports for an arm64 phone
      (estimate before the sky: +14.5 MB installed, +8.6 MB download).
- [ ] 16 KB pages: on a phone with 16 KB pages (or the 16 KB emulator image, or Settings → Developer options → "Boot
      with 16KB page size" on a Pixel), the app starts and "+ Subject" works. The built APK's 64-bit libraries are 16 KB
      aligned (`objdump -p`, `zipalign -c -P 16`), but no 16 KB device has loaded them.

## 2. Import

### Over USB (MTP), with the ZV-E10

- [ ] Connect the camera: the sync starts by itself; thumbnails picked from the camera's list.
- [ ] A sync that runs out of space stops with the message and the next one carries on from there.
- [ ] A file over 4 GB (one on the card): it transfers, or fails cleanly and is reported.
- [ ] EXIF rewritten into a JPEG on the way in (its place) keeps Sony's MakerNote intact: open it in another app.
- [ ] **New.** After a reinstall and a restore, or with photos copied into the library from another phone: the first
      sync finds camera files that look like the library's by name and size. Up to 20 of them (and 2 GB) are copied
      over and compared at once; more are left on the camera, and the result asks "Copy over and compare" ("복사해서
      비교"). Comparing claims those that hold the same (nothing new in the library) and imports the rest; the next
      sync skips them all. Note how long the comparison takes for a full card. Then, with the question showing again,
      unplug the camera, plug it in again and tap the button: it either compares or fails with a message, as a sync
      on a lost connection does, and never stops quietly.

### From the card (card reader, or the ZV-E10 in Mass Storage mode)

- [ ] **New.** Import tab → "Card or drive" ("카드나 드라이브") → "Choose folder": with a card reader in, the dialog
      opens on the card; choose the card itself. Its name shows, and "Import from this folder" brings in what is new: photos, raw files
      and videos (`PRIVATE/M4ROOT/CLIP`), and none of the videos' thumbnails (`THMBNL`) or smaller copies (`SUB`).
- [ ] **New.** What came over MTP before is skipped, and the other way round: a sync over MTP after importing from
      the card brings nothing twice. A file that only looks the same (name, size, time) is copied over and compared,
      whole, with the library's copy (a JPEG's EXIF aside), then left out: the first such sync reads every one of
      them, so note how long it takes; the folders are remembered after it. A photo deleted from the phone has no
      copy to compare with, so the card brings it back. Compare the times in the viewer with the same shots imported
      over MTP (a card's file times may be read in another zone; capture times come from EXIF either way).
- [ ] **New.** The ZV-E10 set to Mass Storage: the Import tab says so and points to the card section; the dialog
      opens on the camera's drive.
- [ ] **New.** Take the card out: the section says the folder cannot be read and offers another; an import started
      without the card fails with a message, and nothing half-copied is left in the library.
- [ ] **New.** A card with thousands of files: note how long the listing takes compared with MTP.
- [ ] **New (2026-12-24).** Take the card out while an import from it is copying: the import ends with a message
      and what it had copied, and the app stays open (the reader's provider throws something of its own then,
      which only a phone shows).
- [ ] **New (2026-12-24).** Photos on this phone → choose a folder on a card in a reader, edit one of its photos
      and give it a star. Take the card out and open the library: the photo is still listed (without its picture)
      with its star; put the card back: the edit shows again. Then delete the photo from the card elsewhere and
      come back: it is gone from the library. Not known without a phone: whether the system still calls the card's
      volume mounted for a moment after it is out. Then format the card in the camera and put it back: the old
      photos stay listed without pictures beside the new ones (the phone takes it for another card) until the
      folder is unticked once; say whether that is acceptable or wants a way to clear them.

### Times

- [ ] Settings → Camera time zone: "Change" lists every zone (west to east), typing a city narrows the list (also in
      Korean or Japanese), and the first entry is "Same as the phone". Choose a zone other than the phone's, sync or
      adopt a photo from the camera, and check its time in the viewer and where the Location matching puts it. "Read
      the times of photos in the library again" changes the times of the photos already there; then "Match items
      without a location again" on the Location screen (Import tab → "Camera clock, Timeline and adding locations").
- [x] The ZV-E10 writes `OffsetTimeOriginal`, `OffsetTimeDigitized` and `OffsetTime` (+09:00) in its raw files too
      (seen in the details, 2026-10-15), so the zone comes from the file and the camera time zone setting is only for
      files with none.
- [ ] Shoot a video between two stills and import them: the video's creation time (UTC in the file) falls between
      the stills' in the viewer.

## 3. Library

- [ ] The fast scroller handle appears when scrolling a long library, follows it, and dragging it names the month.
      Tapping elsewhere on the right edge still opens photos.
- [ ] "Show photos from" (everything, camera and Latent, this phone) filters as named.
- [ ] Cull: `P`, `X`, `U` and `1`–`5` in the viewer with a keyboard; on the phone the Pick and Reject chips next to
      the stars; the flag badge and the dimmed rejected photos in the grid; "Flag" in the selection bar; "Show
      flagged" filters; "Trash rejected photos…" asks first and sends them to the trash (phone photos go through the
      system's question).
- [ ] Find (magnifying glass beside the library menu): the camera and lens lists fill in a moment after the library
      opens, the first time slowly on the S24 (9,000 phone photos read once in the background, 4 at a time: how long
      until `ZV-E10 (n)` and the phone's camera show, whether the library stays smooth meanwhile). Camera, lens, ISO
      and focal length (35 mm terms), when (7 and 30 days, years), with or without a place, edited or not, and part of
      the file name; the chip "Find · n conditions" beside the filters takes them off. A photo whose file says nothing
      (screenshots, downloads) is never found by a condition on it. Raw files are found by what their JPEG says;
      compare whether Sony ARW's lens names read the same way as the JPEG's.
- [ ] **New (2026-12-24).** Find by aperture and shutter speed: after the update to the build that has them, every
      file is read once more in the background (how long on the S24's 9,000 phone photos; thumbnails of newly added
      photos and the trash no longer wait behind it, and leaving and coming back to the app still picks up a file
      put into the folder meanwhile); camera and ISO find photos meanwhile as before, and 찾기 says under its
      title how many photos are still being read, counting down, and nothing once it is done. Then the ranges find what
      the viewer's line of details says: a phone's f/1.7 under "Wider than f/2.8", a kit lens at f/8 in the middle,
      a tripod shot of some seconds under "1 s or longer", and whether an ARW says the same as its JPEG.
- [ ] HEIF (a newer Sony in HEIF mode, or a phone set to HEIC): `.HIF`/`.HEIC` files show in the library with
      thumbnails, open in the viewer, edit in the editor, and "Save a copy" makes an `_edited.jpg` with the camera's
      Exif; the HEIF file itself is never changed (size and date the same), and a place found for it goes in a `.xmp`
      sidecar. Not tried with a real HEIF file: ExifInterface reads HEIF but cannot write it. The editor works on 8
      bits; a 10-bit HEIF in HLG or PQ is shown in HDR by the viewer (section 4, "HDR photos").
- [ ] Compare (select two to four photos, "Compare" in the selection bar): two stand one above the other on a phone
      and side by side in a wide window, three or four in two rows; pinching or double tapping one zooms and moves all
      of them together; Pick, Reject and stars work under each photo (a raw and JPEG pair is flagged together); the
      picture is the file as it is, a raw file or an edit kept as settings drawn for the size of its place. Note
      whether a full-size 24 MP JPEG four times at once is too heavy for the S24 (memory, how long until sharp), and
      whether zoom stays in step when the photos differ in shape.
- [ ] **New (2026-12-30).** A picture's way on all cores (the owner, 2026-12-30: memory and time). A Sony raw file is
      unpacked, and any picture turned upright, mirrored, shrunk and cut, on all of the phone's cores; on a
      computer's four the steps take a third to a seventh of the time and every pixel is the same. Nothing of this
      was timed on a phone, where the cores differ in speed. Note, with a 24-megapixel ARW held upright: how long
      the editor takes to open it and to show a crop or a quarter turn, against a nightly from before; that it
      looks as it did; and that leaving the editor while it opens leaves nothing behind (the next photo opens).
- [ ] **New (2026-12-28).** Raw files in Compare (the owner, 2026-12-28: they loaded slowly). Each was the grid's
      400-pixel thumbnail, made in turn on the one slow thread that also makes the library's thumbnails; now the
      thumbnail shows at once where there is one, and the photo drawn for its place comes over it, one photo at a
      time. Nothing of this was timed on a phone. Note, with two and with twelve raw files, some edited: how long
      until the first picture and until the sharp one, right after an import (no thumbnails yet) and later; that a
      raw file held upright stands upright; that an edited one shows its edit; that the sharp picture comes without
      a jump in place or colour; and that a `.dng.tiff` and a video still show.
- [ ] **New (2026-12-24).** Compare with five to twelve photos selected: they stand small, three across on the phone
      held upright and four across in a wide window, each with Pick, Reject and a ✕ at its corner and no stars; the ✕
      takes a photo out of the screen only. At four the stars come back, at two the ✕ goes. Note whether twelve
      full-size JPEGs open quickly enough on the S24, whether the ✕ is easy to hit without moving the picture, and
      whether zooming twelve together stays smooth. Turning the phone keeps what was taken out.
      After taking photos out until two are left, pinch into one: it is as sharp as when only those two were
      opened in Compare (each is loaded again for its larger place; whether that shows as a flicker).
- [ ] Selecting several photos: rating, paste edit, share, delete, RAW to JPEG.
- [ ] Right click menu, with a mouse on a tablet or laptop window: open, select, paste, share, delete.
- [ ] Albums: "Add to album" from the selection (also with the typed name of a new album: the name box could not be
      tried in the tests), "Albums…" in the menu to look at one, the chip that leaves it, "Take out of album", deleting
      an album.
- [ ] **New.** The library's files while two things touch them: start saving an edit of a large raw file (Done) and
      at once trash another photo, then come back to the library: the trash waits for the save (note how long) and
      both are done. Export a raw file to JPEG ("RAW to JPEG") and switch to another app and back during it: the new
      JPEG shows up once, whole. Afterwards, in a file manager showing hidden files, nothing named `.…-copying.…`,
      `.…-tagging.…` or `.…-writing.…` is left in `DCIM/Latent` (only a stopped move leaves one).
- [ ] **New.** The thumbnails of camera JPEGs (made from the preview inside the file) come up as quickly as before,
      and none is blank.

### Photos on this phone (other apps' photos)

- [ ] "Photos on this phone…" lists the folders with counts; `DCIM/Camera/` is pre-ticked the first time. A folder
      sorted into years and days (like `2026/2026-10-08/`) counts as one choice.
- [ ] Listing `DCIM/Camera/` (9,172 photos on the S24): note how long until the grid is full, and whether scrolling
      stays smooth while it runs (87 s one at a time before it was made four at a time).
- [ ] Thumbnails of phone photos keep up with scrolling. If not: try `ContentResolver.loadThumbnail`.
- [ ] Editing a phone photo and tapping Done changes nothing in the file (compare size and date in a file manager)
      and the grid thumbnail shows the edit.
- [ ] "Save a copy as JPEG" puts an edited JPEG in `DCIM/Latent`, with its location.
- [ ] Deleting a phone photo shows the system's own confirmation, and the photo goes to the system trash. The viewer
      moves on to the next photo afterwards. **Changed 2026-12-24, never seen on a phone before or after:** the
      request used to name each photo as a file (`content://media/external/file/…`), which the system's provider
      refuses by its source ("All requested items must be Media items"), so deleting may have closed the app; it
      now names pictures and videos as such. Try a JPEG, a raw (`.dng` from Pro mode), a video, and several from
      the library's selection; a refusal now shows "휴지통으로 옮기지 못했습니다." If a raw is refused, say so: the
      system may not count it as a picture. *The owner, 2026-12-28, nightly 633: deleting works, with the system's
      question, and the photo is then in Samsung Gallery's trash; which kinds of file were tried is not recorded.*
- [ ] **New (2026-12-28). Basic behaviour, deleting.** Give a phone photo an edit and stars, delete it in Latent and
      say yes to the phone: the message says it was moved to the trash, and Latent's trash (보관함 메뉴 → 휴지통)
      shows it with its picture, as Samsung Gallery's trash does. Pick it there and tap 되돌리기: the phone asks,
      and after yes the photo is back in the library with its edit and stars. Delete it again and tap 완전히 삭제:
      Latent asks, then the phone, and the photo is gone from both trashes. **Written from the published source of
      Android's media provider and tried only against a stand-in for it. Not known on the S24:** whether One UI tells
      an app of another app's files in its trash at all (if not, the photo is dropped from Latent as before, and its
      edit with it: say so); whether the picture shows in Latent's trash for a photo deleted from the viewer after
      swiping far (its thumbnail is made as the question is put); a video shows no picture there.
- [ ] The same from the other side: delete a phone photo that has an edit in Samsung Gallery, come back to Latent:
      it is in Latent's trash. Put it back in Samsung Gallery: it is in the library again with its edit. Empty
      Samsung Gallery's trash: it is gone from Latent's too. And a photo deleted in Samsung Gallery by its own
      means may go to a trash of Samsung's that the system does not count as its own: then Latent drops it as
      before, which is worth knowing.

### Viewer and video

- [x] Pressing play no longer leaves the video black until a seek (S26, 2026-10-15: the picture's surface was only
      made once playback ended; the video is now drawn on a texture). [x] No flash and no stretched first frames at
      the start (S26, 2026-10-15, a landscape 1080p video: the view stays hidden until the picture's size is known).
      Still to try: a portrait video, a 4K one, one with a rotation flag, and one with a non-square pixel shape.
- [ ] A video plays in the viewer with the player's controls; swiping to another photo stops it; rotating the phone
      keeps working.
- [ ] A video the phone cannot play is offered to another app instead of leaving the viewer stuck.
- [ ] Share and delete of a video.
- [ ] Plus, minus and 0 zoom with a keyboard; a "125%" label shows while zoomed; pinching and double tapping still
      work.
- [ ] Swipe quickly through several edited ZV-E10 raw files in the viewer: the last one shows without waiting for the
      ones before to finish developing (logcat `RawDevelop`, the `decode` times). Open an Expert RAW and go back at
      once: the library comes back without a pause.

## 4. Editor

- [ ] Tap a slider's number: the box to type a value opens with the number selected and the keyboard up; `±` flips
      the sign; OK applies; Reset puts it back; two taps on the number reset it.
- [ ] "Swipe to edit" (editor menu): up and down pick a setting, left and right change it. Note whether a swipe
      across the whole width (the setting's full reach) is too much or too little, whether 40 dp is a good step
      between settings, and that a second finger still pinches to zoom.
- [ ] Clipping marks (menu, or `J`): red where bright detail is gone, blue where dark is, on a real photo.
- [ ] "Auto level" in the crop tool on photos with a horizon or building edges; on one with none it says so.
- [ ] A mirrored photo (flipped in another app, or a front camera that marks its pictures mirrored instead of turning
      them; Exif orientation 2, 4, 5 or 7): the thumbnail, the viewer, the editor, the full-size detail, a crop saved
      as JPEG and a share copy all show it the same way round. Since 2026-10-21 the editor mirrors it as the thumbnail
      does (before, it showed 2 and 4 unmirrored and 5 and 7 on their side).
- [ ] **New.** Crop a camera JPEG taken on its side (or straighten it) and save: the saved picture stands upright in
      Latent and in another app, and keeps its camera, lens and date in the details.
- [ ] "Versions…" (editor menu): keep the edit under a name (the name box with the keyboard), open it later, delete
      it; opening one is a single undoable change and counts after Done.
- [ ] **New.** Healing: put a spot, then drag its source handle half over the spot itself: the spot fills with the
      texture beside it, without a smear or a streak in one direction, in the preview and in the saved picture
      (also on a photo shown turned).
- [ ] **New.** Noise reduction, texture and sharpening all up at once on a large photo: the preview (graphics
      processor, in bands of 256 rows) and the saved picture show no line or step between bands.
- [ ] Colour range ("부분" / Masks → "+ Colour", and the swatches under "Only this colour" of any mask): the blue of a
      sky or the green of leaves is changed and nothing else; grays stay; the range slider widens and narrows it. The
      graphics processor's shader and the CPU renderer must agree: compare the editor's preview (graphics processor)
      with the saved picture, and watch for a shader that fails to compile on the phone (the editor would still work,
      slowly, on the CPU; look in logcat for GpuTone). Note the time of a full-size save with a colour range.
- [ ] **New (2026-10-27).** Photo colour picking (Masks → Only this colour → Pick from photo): use generated colour
      patches and a real photo. Tap/drag the upright whole photo; the crosshair and offset magnifier must match
      the sampled region in portrait/landscape, EXIF rotation/mirroring, lens correction and with a crop saved.
      Letterboxing selects nothing. This temporary preview includes global tone/healing/earlier masks but excludes
      the selected/later masks and final LUT/grading; final effects return on Apply/Cancel.
- [ ] Picker lifecycle: entering selects nothing; Apply changes hue only and one Undo restores it; Cancel/Back and
      a same-hue Apply add no history. Gray/black explains an invalid sample, retaining the last valid candidate.
      Rotate while picking and keep the candidate; navigate away during preparation and reject stale work.
- [ ] Picker accessibility/one-hand checks: actual TalkBack move actions and keyboard/D-pad move by 1%; hue is not
      announced for every drag event; Apply/Cancel stay reachable at 200% text in portrait and landscape, and the
      magnifier does not cover the finger's sampled point. The synthetic Compose captures are not device proof.
- [ ] Hide Show colour swatches from the colour panel menu; picker, current hue/range and applicable Any colour
      remain. Reopen editor/app and verify the preference; backup restore does not change this device preference.
- [ ] Run `GpuToneOnDeviceTest#pickedColourAfterEarlierMaskAgreesWithTheProcessor` on a GPU-capable supported
      phone (no personal photo needed); existing CPU/GPU tolerances must pass. Compilation alone is not parity proof.
- [ ] Lightroom presets (editor → Filters → "Import Lightroom presets…"): pick one or several `.xmp` files (a preset
      exported from Lightroom Mobile or Classic, or a photo's sidecar); they show up under the user's own filters under
      their names, with the message of what was not taken over (white balance in kelvin, lens corrections,
      calibration, local adjustments...). Not tried with a file from Lightroom itself: the reader was written from the
      format and tested with a hand-made file. Compare the same photo in Lightroom and here with a preset applied: the
      look should be near, not equal (the processing differs); report which settings are far off. Other apps' file
      pickers may not offer `.xmp` by type; any file can be picked.
- [ ] **New (2026-12-24).** An `.lrtemplate` (a develop preset of Lightroom Classic before 7.3, from its
      `Develop Presets` folder or a preset pack) through "Import Lightroom presets…": it shows up under its title with
      the same look as the same preset converted to `.xmp` by a newer Lightroom. **Written from the layout of the
      format and tried only with hand-made files.** An export or metadata preset (also `.lrtemplate`) is counted
      among the files that had no preset to take.
- [ ] **New (2026-12-24).** "Save as Lightroom preset…" (editor → Filters, enabled once the edit changes the colours):
      the save dialog suggests `Latent.xmp`; rename it and save. The message says it was saved and, with a LUT, a
      mask, healed spots or glow in the edit, that those are not in it. **Not tried with Lightroom itself:** import
      the file in Lightroom Mobile or Classic (Presets → Import), check that it appears under the file's name and
      that its sliders read as here (exposure in stops, the others in hundredths), and compare the same photo with
      the look here and the preset there. Import it back here too: it comes back as the same look. **Unknown:**
      whether the white balance gets through on a raw photo there. The preset carries it as `IncrementalTemperature`
      and `IncrementalTint`, the relative scale Lightroom uses for JPEG and TIFF; for a raw file it works in kelvin,
      and may ignore the two. Apply a warm preset to a raw and to a JPEG in Lightroom and note what each does.
      Choosing an existing `.xmp` in the save dialog replaces it; with the folder's app gone (a card taken out
      before the dialog answers) the old preset is still there afterwards.
- [ ] LUTs (editor → Filters → "Import LUT…"): pick one or several `.cube` files, a usual 33-point one (a film look
      from a LUT pack) and a 65-point one. They show up in a row of their own under the filters, each on the picture;
      tapping one lays it over the photo, the "LUT intensity" slider doses it, and a filter chosen afterwards leaves it
      on. A 1D LUT, a file of another kind and a broken one are refused with the reason (and the line); other apps'
      file pickers may not offer `.cube` by type, so any file can be picked. Held down, a LUT leaves the list; a raw
      file or phone photo edited with it still shows it afterwards (the table stays while something uses it), a library
      JPEG has it baked in anyway.
- [ ] LUTs on the graphics processor: the shader and the CPU renderer must agree. Compare the editor's preview
      (graphics processor) with the saved JPEG and with a share copy of a raw file. The shader was written without a
      phone to compile it on: if it fails, logcat shows a `GpuTone` warning and the editor still works, slowly, on the
      CPU. (`GpuToneOnDeviceTest` measures the same: see the end.)
- [ ] LUT speed and memory: dragging a slider with a 65-point LUT on (the table, about 3.3 MB, is handed to the shader
      with every frame); a full-size save and a raw export with one; the filter strip with many large LUTs imported
      (each tile is drawn with its LUT; about 16 MB of tables are kept at hand, the rest read again from their files).
- [ ] Sony's S-Log3 → Rec.709 LUTs (for the ZV-E10's S-Log3 video) expect a flat Log picture: on an ordinary JPEG or
      raw file they come out far too contrasty and saturated. The panel says so before the first LUT is imported, when
      a LUT with "Log" in its name is chosen, and in the import message; check that the wording makes sense, and
      whether Sony's Creative Look LUTs, if any are found as `.cube`, look as in the camera.
- [ ] Speed with every tool, glow, painted mask and healing at once: preview about 340 ms a step, a JPEG saved in
      about 4 s, a raw exported in about 6 s on the S24 Ultra (measured); the S26 not yet.
- [ ] Open a raw file in the editor and close it at once, then export it: the export starts without waiting for the
      editor's development to finish.
- [ ] **New (2026-12-23, PRs #70 to #75).** Opening: an edited raw file or phone photo in the viewer shows its
      edit from the first frame (the library's thumbnail, then the full rendering), never the unedited file for a
      moment, also on the photos to either side while swiping; one whose stored edit cannot be read shows the file.
      Note the time until the editor's first preview on a large raw file and a 50-megapixel JPEG, and until the
      Filters tool's tiles are filled the first time it is opened.
- [ ] **New.** White balance from the photo (Colour → *Pick neutral*, or `W`): on an ARW, a phone DNG and a JPEG,
      tap a grey card or a white wall in shade: it comes out neutral and the rest plausible; a blown window and a
      black shadow are refused with the reason and the last good sample is kept; Apply is one step of undo, Cancel
      and Back none; *Reset WB* shows only once temperature or tint has moved.
- [ ] **New.** Split before and after (the button on the picture, or `Y`): the divider follows the finger without
      lag, both halves keep the crop and line up to the pixel, a slider moved meanwhile changes only the edited
      half, and undoing back to an edit that changes no colour ends the split by itself. TalkBack reads the divider
      and can move it.
- [ ] **New.** Curves: the histogram behind the curve is readable without hiding the curve; the four presets and
      two taps on a point (kept apart by more than a third of a second: nothing) behave as said.
- [ ] **New.** Crop: 5:4 and 7:5, *Swap ratio*, *Flip vertically* (also on a photo already turned or mirrored by its
      Exif), *Reset crop* keeping turns and straightening, and the guides (thirds, golden, diagonals, 6×6): whether
      the diagonals and the 6×6 lines can be told from the picture, and whether the row of buttons wraps or scrolls
      on a narrow phone at 200% text.
- [ ] **New.** Mask overlay (Masks → *Show overlay*, or `O`): the red veil covers exactly what the mask changes,
      tone and colour range included, on a subject, a sky, a brush, a linear and a radial mask; it keeps up with a
      brush stroke and a dragged handle and is never the last mask's veil for a moment after another is chosen.
      Whether its strength hides too much of the picture. *Duplicate* and *Reset adjustments* are one undo each.
- [ ] **New.** A mask's Whites, Blacks and Vibrance, vibrance at −1 on a vivid colour too: the preview (graphics
      processor) and the saved picture agree.
- [ ] **New.** Vignette midpoint and feather, grain size, sharpening masking: with midpoint or feather away from 0
      on a plain sky, no rings in the preview or the saved picture; grain at size −1, 0 and +1 on a full-size save
      (how coarse +1 feels); masking at 1 leaves a sky's noise unsharpened and keeps edges crisp, with no step
      between the bands of a large photo. The shaders for these were written without a phone to compile them on:
      look in logcat for `GpuTone` and `GpuDetail` warnings, and run `GpuToneOnDeviceTest` and
      `GpuDetailOnDeviceTest` (see the end). A Lightroom preset with a vignette midpoint, grain size and sharpening
      masking set: compare with Lightroom, near and not equal.

### Subject and background masks (U²-Netp on LiteRT)

The owner tried it on the phone on 2026-10-21 and found it fine overall, which let the sky mask go ahead; the
items below stay open until each is looked at. Read the times with `adb logcat -s SubjectMask`.

- [ ] First start: the first "+ Subject" after the app starts sets the model up (logged as "set up in … ms"). Note
      whether the GPU sets up, or the log says it fell back to the CPU, and why; how long from the tap to the mask,
      cold and the second time (logged "first (cold)" and "warm"). Is the GPU worth its 3.3 MB (if it is not faster,
      or not much, `litert-gpu` can go)?
- [ ] Latency, S24 Ultra and S26: cold and warm, GPU and CPU (`SegmenterAccelerator` order in `LiteRtSegmenter`), and
      the whole outline ("Outline … in … ms: picture, model, edges").
- [ ] Quality on people (hair against sky and against a busy background), pets (fur), food (a plate on a table),
      products (a thing on a plain ground), and pictures with no clear subject (a landscape: "Nothing stands out" or a
      sensible guess?), several people, a small subject far away. The edges should follow the picture, not stop a few
      pixels short or long; an edge between two colours of the same brightness should not be too soft.
- [ ] Background: is the same outline, inverted; tapped after Subject it appears at once (no second run). Painting on
      Background adds to the background, Erase takes from it; on Subject the same for the subject. Feather softens the
      outline's edge.
- [ ] Alignment: add a subject mask, then crop, rotate by 90°, straighten, flip and tilt (perspective): the mask stays
      on the subject in the preview and in the saved JPEG; the same on a raw file's export and on a phone photo's saved
      copy.
- [ ] Graphics processor against the CPU renderer: the preview (shader) and the saved JPEG (CPU or shader in strips)
      agree at the mask's edge; a shader that fails would show a `GpuTone` warning.
- [ ] Memory and time on a 24 MP raw: tap "+ Subject" on a ZV-E10 raw (the model sees the editor's 1500 px picture),
      then export the raw with a subject and a background mask and several others: note the time and whether memory
      holds (six masks keep six grids of 1024 cells at hand).
- [ ] Painting on a detected mask stays smooth (its grid is 1024 cells, a brush mask's 384).
- [ ] A phone where LiteRT cannot run (none known): the buttons disappear with one message, and every other mask
      works.

### Sky masks (EfficientViT-Seg B1 on LiteRT)

Built 2026-10-22 on the subject masks' path; read the times with `adb logcat -s SubjectMask`.

- [ ] **New.** "+ Sky" ("+ 하늘") on a photo, then darker exposure and more saturation on it, and "All but the sky"
      (Invert): the edges follow the horizon and the trees in the preview and the saved JPEG; brush add and erase work
      on it. "Finding the sky…" shows while it looks.
- [ ] **New.** The first "+ Sky" logs "set up in … ms" for the sky's model: whether the GPU takes it, or the log says
      it fell back to the CPU (the model's `GATHER_ND` and `BROADCAST_TO`). Note the cold and warm times.
- [ ] **New.** Quality: tree branches and wires against the sky, haze, sunsets, night, reflections in water, a sky
      seen through a window, a portrait photo (stretched to the square the model takes), a photo with no sky ("No sky
      was found").
- [ ] **New.** Subject and sky on one photo: each model is set up once (two "set up in" lines), and both masks stay.

### HDR photos (viewer and editor)

Needs a phone with an HDR screen (S24 Ultra, S26) and an Ultra HDR JPEG from its camera (or a Pixel's), and a
10-bit HEIF if one is at hand.

- [ ] **New.** Open an Ultra HDR photo from "Photos on this phone" in the viewer: its highlights are brighter than the
      rest of the screen, as in Google Photos; swipe to an ordinary photo, and the screen goes back to normal
      brightness; leave the viewer, and the library's colours are as before. Note how long the photo takes to turn
      HDR after it is in front, and whether the bars and buttons around it look too dim or too bright meanwhile.
- [ ] **New.** A 10-bit HEIF in HLG or PQ (a phone set to HDR HEIF, or a newer Sony's HLG stills): shown in HDR in the
      viewer as above. An 8-bit HEIF or an ordinary JPEG is shown as before. A photo with an edit drawn over it (a
      phone photo or HEIF with an edit) is shown with its edit, in SDR.
- [ ] **New.** Memory: swipe through a dozen HDR photos one after the other: no stutter that grows, no crash.
- [ ] **New.** Open an Ultra HDR photo from the phone's camera in the editor: the note ("HDR 사진입니다…") says once
      that it is saved without its HDR brightness. Darken it (tones only) and save: on an HDR screen the saved photo
      shows no HDR brightening, in Latent's viewer and in Google Photos (before 2026-10-22 a tone edit kept the
      original's gain map, made for other tones). Revert: the original, gain map and all, is back. A crop or
      straightening saves without one too.

### Older Sony ARW white balance

- [ ] Open an original ILCE-7M2/7RM2 ARW whose as-shot white balance is only in encrypted SR2: the editor must show
      a developed photo, not only the viewer's embedded JPEG. Judge neutral objects and skin against the camera's
      JPEG. Save/reopen and Cancel as usual; decoding success alone does not prove pleasing or accurate colour.
- [ ] Recheck the owner's ZV-E10 ARW (raw-IFD white balance) for unchanged neutral colours and the existing crop/lens
      behavior. Do not infer compatibility with all Sony compression modes from these tests.
- [ ] GPU/CPU and phone memory checks remain outstanding. On the JVM, the public rawsamples.ch ILCE-7M2 decodes
      with WB `[2.15625, 1, 1.96875]` and develops a 756×503 proxy. The published 7RM2 sample currently has a private
      pointer inside its JPEG preview and remains rejected; obtain a structurally valid original before claiming
      that sample works. See [the decoder follow-up](device-results/2026-10-27-sony-sr2.md).

### Phone raw files (DNG)

Tried with two Galaxy S26 files (2026-10-20): both modes write *linear* DNGs (three samples a pixel). Pro mode
(lossless JPEG, 4080x2298) now develops, upright and in plausible colours, in about 0.6 s to read on a computer.
Expert RAW (JPEG XL, 4000x3000) develops too, through jxlatte (MIT, `third_party/jxlatte`, patched to need 384 MB of
heap instead of more than 1.2 GB), in about 1.3 s to read on a computer. Its samples stay under an eighth of white
(the brightest 8026 of 65535) with a `BaselineExposure` of +3, which the reader now applies, as far as the brightest
sample reaches white: it then looks as bright as the phone's JPEG. Pro mode's is 0.

Host check (2026-10-22): owner-supplied 4080×2298 lossless-JPEG and 5712×4284 JPEG-XL linear DNGs decoded and
produced upright previews. **Correction, 2026-10-29:** the reader then used the wrong tag, `0xC742`, so the earlier
claim that both lack OpcodeList3 is unverified here. Recheck the standard tag 51022 (`0xC74E`) when those files are
available again; they are not in this validation environment. These runs do not verify lens geometry against a
camera JPEG. Private samples stay outside Git.

Host check (2026-11-30): an owner-supplied Galaxy S26 Expert RAW file of 24 megapixels (5712×4284, DNG 1.7,
firmware `S942NKSU5BZJB`), which the owner reports closes the app when it is opened, holds the whole picture in one
JPEG XL strip: one lossless frame of 391 groups, where the 4000×3000 files had 12 megapixels to a frame. On a JVM
the read ran out of memory with a 768 MB heap and passed with 1 GB (4000×3000 needs 384 MB); the app's heap was
512 MB on the S24 Ultra ([report](device-results/2026-10-27-s24-release.md)) and is **not measured** on the S26.
Read a group at a time it passes with 288 MB, of which the file and the samples kept are 197 MB, in about 7 s on a
slow computer, and gives the samples it gave before and libjxl 0.13.0 gives (SHA-256 over the 73,410,624 samples).
The viewer shows such a file through the phone's own decoder and its embedded JPEG; the app's reader runs in the
editor, for a stored edit, and for a share or a copy as JPEG. Nothing here was tried on a phone, and the file stays
outside Git.

Public-sample check (2026-10-29, [PR #52](https://github.com/noctilane/Latent/pull/52)): Open Camera Pixel 2 XL
and Honor 6A DNGs, plus MotionCam Tools Pixel 10 Pro 10-bit / 12-bit DCG exports, pass host metadata/sensor probes
and four API 36 ARM64 emulator tests (thumbnail, preview and full JPEG export). The existing red-aligned crop policy
remains, including two omitted MotionCam rows. Real samples all have orientation 1; Open Camera writes an empty
OpcodeList3 at standard tag `0xC74E`, while MotionCam omits it. All eight orientations are covered synthetically.
Claude's review found that the reader and fixtures used the wrong OpcodeList3 tag; PR #52 corrects both and adds
a standard-tag regression. No physical-phone colour or memory acceptance is implied.
[Sources, hashes, crop details and limits](device-results/2026-10-29-phone-dng.md).

- [ ] Pro mode on the S24 and the S26 with RAW (or RAW and JPEG) on: the `.dng` appears in "Photos on this phone"
      (`DCIM/Camera/`), with a thumbnail, and opens in the viewer and the editor. If it says it cannot be opened, keep
      the file for a test (`adb pull`) and note why from logcat (`adb logcat -s RawDevelop`, "Cannot develop …").
- [ ] Colours next to the phone's own JPEG of the same shot: white balance, skin, sky, greens. The DNG reader adds no
      extra saturation (`Dng.SATURATION`, 1.0, where Sony files get 1.45); note whether it is too dull.
- [ ] A Pixel with RAW on (if one is at hand): its `PXL_….RAW-02.ORIGINAL.dng` and `PXL_….RAW-01.COVER.jpg` (or
      `.RAW-01.MP.COVER.jpg`) show as one photo with the raw badge, as a ZV-E10's pair does.
- [ ] Two-illuminant DNGs under tungsten/incandescent light: compare neutral whites/grays and skin with the phone's
      JPEG, automatic correction off; record Pro/Expert RAW mode and whether daylight shots still match.
- [ ] Corners and edges: no dark or tinted corners (the gain maps), on the main camera, the ultra wide and a
      telephoto.
- [ ] **New.** For DNGs with supported OpcodeList3 WarpRectilinear (the lens correction chip shows for them), compare
      lens correction on/off against the same shot's camera JPEG: straight grid/building lines, corners, optical
      centre, colour fringes and crop. Check preview versus full export in landscape, portrait and mirrored
      orientations. The warp assumes square pixels; unsupported/malformed geometry is unavailable (no chip), not proof
      of an undistorted lens.
- [ ] **New.** DNG warp performance: measure preview latency and full-export peak memory on the S26 (M1), including a
      large three-plane linear DNG. Synthetic JVM tests do not establish a phone memory budget.
- [ ] The crop matches the phone's JPEG (no grey or black border, no colour fringe from a wrong mosaic start).
- [ ] Brightness next to the phone's JPEG, with automatic correction off: the reader applies a positive
      `BaselineExposure` in the development, only as far as the brightest sample reaches white (Expert RAW: +3, Pro
      mode: 0), and ignores a negative one. A file whose highlights stop it short comes out darker than the phone's
      JPEG; if that happens, the rest would go into the tone stage's exposure.
- [ ] Pro mode and Expert RAW DNGs on the phone: time to open and to save, memory (Expert RAW's JPEG XL needs about
      400 MB while it is read where a tile is a single group, and the file and its samples where it is several,
      about 200 MB for 24 megapixels; the app has a large heap). Logcat `RawDevelop` gives the decode time.
- [ ] **New.** A 24-megapixel Expert RAW file of the S26 (5712×4284, the whole picture in one JPEG XL strip): Edit
      opens it, where the app closed before; so do a stored edit in the viewer, Share and Save a copy as JPEG. Note
      the time to open, whether a copy at full size runs out of memory (the samples and the developed picture are
      280 MiB together), and the heap the phone gives (`adb shell getprop dalvik.vm.heapsize`).
- [ ] A 50 MP Pro mode or Expert RAW file: note how long the editor takes to open it, and whether it runs out of
      memory (the file and the mosaic are both held: about 200 MB).
- [ ] Save a copy as JPEG from a DNG: it lands in `DCIM/Latent` with the camera's Exif and the place.

## 5. Backup and restore

Nothing of this has run on a phone yet; the format is in [`BACKUP_FORMAT.md`](BACKUP_FORMAT.md). None of these checks
needs the app uninstalled or its data cleared. The move across package names is in section 1.

- [ ] S24, Settings → 백업과 복원 → 백업…: the system's save dialog suggests `latent-backup-YYYYMMDD-HHMM.zip`; save it
      in Downloads. Note how long it takes, what the progress line says on the way, the message's counts (photos,
      albums, versions, my filters, LUTs, masks, timeline places, camera imports) against what the app shows, and the
      **file's size** in a file manager. Open it on a computer: `manifest.json` first in a text editor, the entries
      listed in BACKUP_FORMAT, no photo or thumbnail in it. (The file holds places: keep it private.)
- [ ] Restore that file onto the **same phone**, clearing nothing: the summary should find every photo (N of N, none
      left out), say 0 replaced, and after confirming change nothing visible; a second restore of the same file the
      same (versions, filters, places added: 0).
- [ ] Then give one photo another rating, take one out of an album, delete a filter of one's own, and restore again:
      the summary counts the rating as replaced; afterwards the rating is the backup's, the photo is back in the album,
      the filter is back. Photos added to albums after the backup stay in them.
- [ ] **New.** In a file manager, move one edited photo of `DCIM/Latent` into another day's folder, and restore: it is
      still found (by its name, size and the moment it was taken) and keeps its edit. Since 2026-10-22 a photo of the
      same name and size taken at another time is not taken for it: it is listed as not found instead.
- [ ] Cancel a restore while the timeline goes in (a long timeline makes this easy): the message says nothing was
      taken over, and albums, versions and the place count on the Location screen are as before.
- [ ] Restore the S24's file on the **second phone** (S26). Without copying any photos over, the S24's photos are
      listed as not found and only the rest (filters, LUTs, the timeline, camera imports, settings) comes in. If the S26
      is to have some of the S24's library, copy a day's folder of `DCIM/Latent` (with the same folder under the hidden
      `.originals`) over first: photos found and the names of those not found make sense; raw edits, edited library
      JPEGs ("Back to original" offered, editor opens with the edit's sliders), phone photos' edits, LUTs and subject
      and sky masks render as on the S24 (a missing mask outline would say so in the editor); albums and versions are
      there; the Location screen's place count equals the S24's.
- [ ] On the S26, photos of `DCIM/Camera` on the S24 are not there: they are listed as not found, the message points to
      "폰에서 지운 파일" under Camera, and nothing fails.
- [ ] After the restore on the S26, connect the ZV-E10 and sync: nothing that was imported on the S24 is downloaded
      again (logcat `CameraSync`: "… to import" counts only new files), also with the phone set to another time zone.
- [ ] Online maps on on the S24, off on the S26: after the restore they are still off, and the message says so. With
      them on on the S26, they stay on.
- [ ] A backup saved to and restored from Google Drive (or another cloud folder in the file dialog): the save works,
      the restore reads it (it is copied into the app first); note how long for a large file, and whether cancelling a
      backup to Drive deletes the unfinished file or says that it could not.
- [ ] Big timeline: back up and restore with the real one (count on the Location screen, about how many years). Time of
      each, the file's size (the JVM test makes 150,000 places into 1.6 MB), and whether the app stays smooth meanwhile.
- [ ] Rotate the phone and leave Settings while a restore runs: it carries on, and its progress and message are there
      when Settings is opened again.
- [ ] Japanese and English: the section and the summary read well and nothing is cut off in the dialog.
- [ ] **New (2026-12-24).** Automatic backups (자동 백업, below the two buttons): "폴더 고르기…" opens the system's
      folder dialog; choose a new folder under Documents. The first backup is made at once: "폴더: …" and "마지막 자동
      백업: …" show, and the Files app lists one `latent-backup-auto-YYYYMMDD-HHMM.zip` there and no `.part`. Restore
      it with 복원… as any other. Opening the app again the same week makes no second one.
- [ ] The same with a folder on a card or a USB drive, then with the card out: the settings say that the folder cannot
      be read, the library opens as usual, and the next opening with the card in makes the backup. And with a folder
      that a sync app (Drive, Syncthing, a NAS app) watches, if the folder dialog offers one: whether the rename from
      `.part` gets through, or the settings say that the backup could not be saved.
- [ ] Put two files named `latent-backup-auto-20250901-0000.zip` and `…-20250908-0000.zip` (as another phone would
      have left them) and a backup saved by hand into the folder, then set the phone's date a week on and open the
      app, five times over: of the backups the app made itself the newest four stay and its oldest is gone; the two
      put there, the one saved by hand and any other file are untouched. Put the date back afterwards.
- [ ] "끄기" turns them off: the folder line goes, the files stay, and a week later no new one appears. With a large
      library, choose a folder and tap "끄기" while "백업하는 중…" still shows: no `.zip` and no `.part` is left in it.
- [ ] Take the card with the folder out and open the app a few times within the hour: the library opens as quickly as
      without automatic backups, and the settings keep saying that the folder cannot be read.

## 6. Location and the map

- [ ] "Camera clock" steps (±1 min, ±10 min, ±1 h) and the sentence under it; "Match again" for photos without a place
      uses the offset.
- [ ] Import the Timeline export again in the new app (the old app's copy is gone): the message gives the places
      added.
- [ ] **New.** The same import: if the export has stays longer than a week, or ending before they begin, the message
      says how many were left out; the import does not crash, and the place count on the Location screen is about what it
      was in the old app.
- [ ] Record location in the background for hours (a day out): the notification stays, the battery holds, and the
      photos of the day are placed.

### Map (online maps)

- [ ] Settings → online maps switch: turning it on asks first, off does not; "Photos on this phone" opens the folder
      question in the library.
- [ ] The Map tab starts out explaining; "Turn on online maps" asks first; Cancel leaves it off; nothing is downloaded
      until yes (check with the phone's data monitor or a proxy).
- [ ] With it on: tiles load, attribution shows, pinch, double tap and the buttons zoom, markers show counts, a marker
      with few photos opens a strip of them, one with many zooms in.
- [ ] About 9,000 located photos: marker drawing keeps up while panning.
- [ ] Turning online maps off from the map's menu returns to the explanation.
- [ ] Tapping "© OpenStreetMap contributors" opens OpenStreetMap's copyright page in the browser.

## 7. Sharing

- [ ] Settings, sharing and saving: JPEG quality (80, 90, 95, 100) changes the size of what Share makes at a reduced
      size and of copies saved from raw files and phone photos (compare in a file manager). "Leave out the place when
      sharing" on: share a located photo to another app (Messages, a mail app) and look at its details there, or open
      the copy in a file manager / `exiftool`: no GPS. It cleans EXIF GPS tags only; a place written in a JPEG's XMP
      block is not looked for. Off, shares keep the place as before. A video and a raw file shared as they are are not
      changed either way.
- [ ] **New.** With "Leave out the place when sharing" on, share a located HEIF picture at its full size (from the
      viewer, and several from the library): it goes out as a `.jpg` with the camera's details and no GPS, where it
      failed before; the HEIF in the library is unchanged. Off, the HEIF goes as it is. "Edit in another app" still
      hands over the HEIF with its place.
- [ ] Sharing an edited phone photo sends the edited picture, an unedited one the file as it is.
- [ ] Share → the RAW file itself, from a DNG: the chooser offers apps for DNG (sent as `image/x-adobe-dng`).
- [ ] "Edit in another app…" (viewer, More): the chooser lists Snapseed and Lightroom; the picture opens there; what
      they save (Snapseed: `Pictures/Snapseed`) shows up in Latent once that folder is ticked under "Photos on this
      phone…". The library's own file is not touched.

## 8. Settings and screens

- [ ] Library menu → Settings. Tab position (Automatic, Left, Right, Bottom) on a wide window: landscape on a phone,
      an unfolded Fold. Right and bottom suit one hand or the other; a narrow screen keeps the tabs at the bottom
      whatever is chosen. The tab bar has no wide empty band over its buttons.
- [ ] Language → Change opens the phone's per-app language list with English, 한국어 and 日本語; the app follows.
- [ ] Light or dark (like the phone, light, dark): the app follows at once, status and navigation bar icons stay
      readable in each; dark in a light phone and light in a dark one in particular. Colours come from the wallpaper.
- [ ] Size of the pictures in the library (small, medium, large) changes the grid at once, on the phone and in a wide
      window.
- [ ] Trash: 7, 30 or 90 days. Choosing fewer days deletes older trash the next time the library opens (not tried on
      a real trash).
- [ ] "Every EXIF value": off, the photo's details show only camera, lens and exposure in one line; on, the sheet
      under the photo (phone) or the panel beside it (wide window) also lists the values in parts, scrolling on a
      phone. Compare a ZV-E10 JPEG and raw file with `exiftool`: values as recorded (codes such as Flash 16 are not
      spelled out), no row missing that matters, nothing odd on a phone's own photos. Sony's MakerNote is not listed.
- [ ] Set the phone to Japanese: no text is cut off or English where Japanese should be (longest: the setup card, the
      Map tab's explanation, the editor's panel tabs), and the wording reads naturally to a Japanese speaker (the
      translation was written without one checking it; the Lightroom terms for the sliders are used).
- [ ] Galaxy Z Fold 8, unfolded, in portrait and in landscape, and folded: nothing (top bar buttons, the side panel,
      the map's menu, the viewer's bar) is under the camera. The screens now stay out of the display cutout as well as
      the system bars; check that landscape did not gain an odd margin on the camera's side. The side tab rail's
      buttons (Library, Camera, Map, Location) now sit in the middle of the side, not at the top: the Map button was
      under the camera. If the camera still covers something, say which screen; the next step would be a setting to
      put the tabs along the bottom.

## 9. With a build from the computer

These need the debug build and its test APK (`./gradlew installDebug installDebugAndroidTest`). The debug build is
"Latent Debug", `com.latentimage.latent.debug`, beside the nightly: its database is its own and its library is
`DCIM/Latent Debug`, so the nightly's stay as they are. Run a test with

```bash
adb shell am instrument -w -e class com.byeonggon.latent.enhance.<Test> -e jpegSample <path on the phone> \
  com.latentimage.latent.debug.test/androidx.test.runner.AndroidJUnitRunner
```

not with Gradle's `connectedAndroidTest`, whose cleanup uninstalls Latent Debug and its database.

- [ ] **New.** On a phone with the nightly, `./gradlew installDebug` adds a second app, "Latent Debug", and the
      nightly is still there with its library. Latent Debug asks for the `DCIM/Latent Debug` folder (its storage
      steps say so), and neither app lists the other's library folder among the phone's folders.

- [ ] Run `SubjectMaskOnDeviceTest` (with `-e jpegSample <path>`): it reads the model's input and output shapes
      (1 × 320 × 320 × 3 in, 1 × 320 × 320 × 1 out, 0 to 1), finds a plain disc on both accelerators and logs set-up,
      first and warm run times for the GPU and the CPU, and how far the two disagree; with a photo, both outline it.
- [ ] **New.** Run `SkyMaskOnDeviceTest` (with `-e jpegSample <path>` of a photo with sky; `adb logcat -s
      SkyMaskOnDeviceTest`): 1 × 512 × 512 × 3 in, 1 × 64 × 64 × 1 out, a plain sky found on both accelerators, the
      GPU against the CPU, and the cold and warm times.
- [ ] Run `GpuToneOnDeviceTest` (with `-e jpegSample <path>`): it compares the shader with the CPU renderer with a
      33-point and a 65-point LUT and logs the times.
- [ ] A mask whose outline file is deleted (`adb shell run-as com.latentimage.latent.debug rm files/masks/<id>.mask`, then
      reopen the photo): "The outline of this mask is missing" and "Find again". `run-as` works on the debug build
      only.
- [ ] The R8 build made on the computer (`./gradlew assembleRelease -PdebugSignedRelease`, signed with the debug key)
      is the nightly's package with another key, so it installs only on a phone without the nightly: there it opens,
      imports, edits and exports as the nightly does.

## Not yet decided

- Versions as separate photos in the grid (Lightroom's virtual copies). Versions are kept as named looks of one
  photo for now; albums are done.

### Trash rediscovery after a lost database (PR #58)

- [ ] On a disposable test profile/library only, start with intact `.trash/<old-id>` bundles and no matching database records. Regrant folder access; verify that they appear only in the trash, are not automatically expired, and can be restored or explicitly emptied. Check a RAW/XMP and an edited JPEG/kept-original bundle, existing target names, and a new deletion whose database ID reuses an old folder number. Do not uninstall or clear the owner's app to perform this check.
- [ ] Confirm the trash hint in English/Korean/Japanese: photos recovered after reinstall stay until explicitly deleted. Original restore paths and database-only edits/ratings cannot be recovered from files; restored photos use the normal capture-date folders.

Emulator API 36, 2026-11-18: `TrashRediscoveryOnDeviceTest` passed using an in-memory database, unique fixture files and the real granted-folder provider. Verified deduplication, never-expire behavior, RAW/XMP/kept-original restore, and explicit empty. The 13 JVM rediscovery cases additionally cover old-ID collisions, temporary copies, provider enumeration, path boundaries, configured camera time zone and failed automatic expiry. No uninstall/data clear, actual reinstall ownership transition, or physical-phone test was performed.

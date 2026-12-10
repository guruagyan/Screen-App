# ScreenCopy

An Android app that puts a floating **⧉** button over every app. Tap it and you get an **editable copy of whatever is on screen**. You can change the text, move things, delete them, recolour them, add your own text, boxes and pictures, then export the result as a PNG or as an editable HTML page.

## Why it isn't a web app (PWA)

Browsers don't let a web page:
- draw a button on top of other apps, or
- read or capture another app's screen.

That's true on both Android and iPhone, so an app installed from the browser can't do this. iPhone doesn't allow it for native apps either. Android does, through an **Accessibility Service**, so ScreenCopy is a small native Android app (Android 10+; screenshots need Android 11+).

## How the copy is made

When you tap the button, the app:
1. **Reads the screen's structure** through the Accessibility API: every piece of text, its exact position and size, images, icons and input fields.
2. **Takes a screenshot** (`AccessibilityService.takeScreenshot`, Android 11+).
3. **Rebuilds the screen in the editor.** For each text item it measures the real pixels to work out the font size, colour, weight, alignment and background colour. Untouched parts show the original pixels, so the copy looks identical. The moment you edit something, that item is re-drawn as live text in the matching style.

If an app blocks screenshots (some banking or streaming apps), you still get all its text and layout on a plain background.

## Get the APK (no Android Studio needed)

1. Create a new GitHub repository and upload this folder's contents (or `git push` it).
2. GitHub Actions runs **Build APK** automatically (see `.github/workflows/build-apk.yml`). It takes about 3–5 minutes.
3. On your phone, open the repo's **Releases → latest** page and tap `ScreenCopy.apk`. The file is also under *Actions → the run → Artifacts*.

Or build locally with Android Studio: open the folder and press Run. With the command line, use `gradle assembleDebug` (Gradle 8.9, JDK 17, Android SDK 34).

## Install and turn on

1. Install the APK. Allow "install unknown apps" for your browser or Files app when Android asks.
2. Open **ScreenCopy**, tap **Open Accessibility settings**, find **ScreenCopy floating button** (under *Installed / Downloaded apps*) and switch it on.
3. **Android 13 and newer:** if the switch is greyed out ("Restricted setting"), go to *Settings → Apps → ScreenCopy → ⋮ (top-right) → Allow restricted settings*, then try step 2 again. The app has a button that takes you straight there.
4. The ⧉ bubble appears. Open any app and tap it.

## Using the editor

| Action | How |
|---|---|
| Select something | Tap it (dashed outlines show everything that was detected) |
| Change text | Tap selected text again, or **Edit** |
| Move / resize | Drag the selected item / drag its round blue handle |
| Style text | A− / A+, Bold, Italic, Align, Fill, colour swatches (Text / Fill) |
| Pictures | **Replace** a detected image with one from your gallery, or add a new **Picture** |
| Add | **Text**, **Box**, **Picture** (when nothing is selected) |
| Remove | **Delete** (fills the spot with the surrounding background colour) |
| Undo / redo | ↶ ↷ in the top bar |
| Export | **Export → Save as picture** (Pictures/ScreenCopy), **Save as web page** (Download/ScreenCopy, still editable in any browser), **Copy all text** |

Edits auto-save. All copies are listed on the app's home screen (long-press one to delete it). The bubble can be dragged anywhere. Long-press it to open the app.

## Privacy

Everything stays on the phone. The app has no internet permission. Captures are stored in the app's private storage until you export or share them.

## Project layout

```
app/src/main/
  AndroidManifest.xml
  java/com/screencopy/app/
    ScreenCopyService.kt   floating button + screen reading + screenshot
    EditorActivity.kt      hosts the editor, saving and exporting
    MainActivity.kt        setup screen + list of copies
    CaptureStore.kt        storage helpers
  assets/editor.html       the editor (plain HTML/JS, no dependencies)
  res/xml/accessibility_config.xml
```

## Known limits

- iPhone isn't possible. iOS doesn't let any app float over other apps or read their screens.
- Text inside pictures, games, maps and video (anything drawn as pixels, not real text) is copied as an image, not as editable text.
- Font matching assumes Android's default font (Roboto). Apps with custom fonts get the right size and colour but a slightly different typeface once edited.
- Accessibility permission is powerful. Only install builds you made yourself from this source.

# AlarmSystem launcher icon

[app-icon.svg](app-icon.svg) is the editable source for the white shield and bell on the app's teal background (`#087F82`). The transparent cutouts also work with themed icons.

- Legacy launchers use `ic_launcher.png` in the `mipmap-mdpi`, `mipmap-hdpi`, `mipmap-xhdpi`, `mipmap-xxhdpi` and `mipmap-xxxhdpi` directories, at 48, 72, 96, 144 and 192 pixels respectively.
- Android 8.0 and later use an adaptive icon with a solid background and a separate [foreground vector](../../android/app/src/main/res/drawable/ic_launcher_foreground.xml).
- Android 13 and later support a monochrome version when the user enables themed icons.

After editing the SVG, update the vector path and export the five PNG sizes. Keep the adaptive artwork within the central 66 × 66 dp of the 108 × 108 dp layer. The SVG scales it up for legacy icons, which lack the adaptive icon padding.

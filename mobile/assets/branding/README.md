# Ikona AlarmSystem

`app-icon.svg` jest edytowalnym źródłem ikony: biała tarcza z dzwonkiem na tle
`#087F82`, zgodnym z kolorem aplikacji. Wycięcia dzwonka są częścią przezroczystości
symbolu, dzięki czemu działają również w ikonie tematycznej.

Android używa:

- PNG `ic_launcher.png` w katalogach `mipmap-mdpi` / `hdpi` / `xhdpi` / `xxhdpi` /
  `xxxhdpi`, odpowiednio 48 / 72 / 96 / 144 / 192 px, dla starszych launcherów;
- adaptive icon od API 26: pełne tło i osobny wektor `ic_launcher_foreground.xml`;
- wariantu monochromatycznego od API 33, gdy użytkownik włączy ikony tematyczne.

Przy zmianie SVG zaktualizuj też ścieżkę symbolu w wektorze Androida i wyeksportuj
PNG w podanych rozmiarach. W adaptive icon symbol pozostaje w centralnym polu
66 × 66 dp warstwy 108 × 108 dp. SVG powiększa go tylko na potrzeby starszych ikon,
które nie mają dodatkowego marginesu adaptive icon.

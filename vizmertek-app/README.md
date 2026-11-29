# Barkács Vízmérték (Android)

Androidos vízmérték és segédeszköz otthoni barkácsoláshoz. Nincs benne reklám, nem kér internetet,
és nem használ külső könyvtárat.

**Telepítés:** töltsd le a [`Barkacs-Vizmertek.apk`](Barkacs-Vizmertek.apk) fájlt a telefonra, nyisd meg,
és engedélyezd az „ismeretlen forrásból” telepítést. Android 8.0 vagy újabb kell hozzá.

## Funkciók

### ◎ Vízmérték
- **Fekvő mód:** tedd a telefont a felületre (pl. polc, asztal, mosógép teteje). Kör alakú libella
  az X és az Y irányú dőléssel.
- **Élen álló mód:** állítsd a telefont bármelyik élére (pl. képkeret teteje, ajtófélfa). Ilyenkor
  csöves libellát mutat. A feliratok elfordulnak, így minden helyzetben olvashatók, és kiírja, melyik oldal van magasabban.
  A két mód között magától vált.
- A dőlést fokban, **százalékban** és **mm/m-ben** is mutatja (lejtéshez, burkoláshoz).
- **Kalibrálás:** nullázás egy vízszintes felületen. Az élen álló módot élenként külön lehet kalibrálni.
- **Rögzítés:** kimerevíti a mért értéket, ha nehezen látod a kijelzőt.
- Hang és rezgés jelzi, amikor vízszintes. A tűréshatár ±0,1° és ±1° között állítható.
- Mérés közben a képernyő nem kapcsol ki.

### 📏 Vonalzó
- cm/mm skála a bal oldalon, hüvelyk a jobb oldalon.
- Két húzható jelölővel két pont távolsága mérhető.
- Bankkártyával kalibrálható (85,60 mm), mert a telefonok gyári DPI-adata nem mindig pontos.

### 🧮 Kalkulátorok
- Festékszükséglet (helyiségméretből, ajtók és ablakok levonásával, rétegszámmal)
- Csempe, járólap, laminált (darabszám, m², dobozok, ráhagyás)
- Lejtés → szintkülönbség, és visszafelé
- Beton, esztrich (m³, zsákszám, cementigény)
- Tapéta (csíkok, tekercsek, mintaismétlődés)

### 📋 Segédlet
- Tipli, fúrószár és csavar összepárosítása
- Előfúrás menetfúráshoz (M3–M12)
- Ajánlott lejtések (zuhanyzó, erkély, cső, ereszcsatorna…)
- Melyik falba milyen fúrás és tipli kell
- Biztonsági tippek és praktikák

## Fordítás forrásból

```
cd vizmertek-app
echo "sdk.dir=/útvonal/android-sdk" > local.properties
./gradlew assembleRelease
# → app/build/outputs/apk/release/app-release.apk
```

Android Studióban is megnyitható: *File → Open → `vizmertek-app`*.

A release APK a debug kulccsal van aláírva, hogy azonnal telepíthető legyen. A Play Áruházba
feltöltéshez saját kulcs kell (`signingConfigs`).

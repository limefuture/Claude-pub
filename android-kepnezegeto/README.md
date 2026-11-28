# Képnézegető (Android)

Saját használatra készült, internet nélküli képnézegető és diavetítő.

## Funkciók

- **Mappaböngésző** az összes tárolón, a **rejtett mappákkal és fájlokkal** együtt
  (a rejtettek halványabban látszanak).
- **Diavetítés** bármely mappából (▶ a felső sávban). Minden indítás előtt beállítható:
  véletlenszerű sorrend, váltási idő másodpercben, almappák bevonása, ismétlés.
- **Lejátszási listák**: képek és mappák vegyesen, sorrendezhetők, átnevezhetők.
  Hozzáadás: a böngészőben hosszú nyomással kijelölöd az elemeket, majd a lista ikon.
- **Képnézegető**: lapozás húzással, csípéses nagyítás, forgatás (csak a nézetben,
  a fájl nem változik).
- **Dupla koppintás**: 1. kitölti a képernyőt → 2. belenagyít a koppintás helyére →
  3. vissza a teljes képre.
- Lebegő ablakban a forgatás ikonnal válthatsz álló és fekvő ablak között.
- Diavetítés közben: koppintásra vezérlők (szünet, előző/következő, forgatás),
  húzással lapozás, nagyításkor az időzítő megáll.

## Engedélyek

- `MANAGE_EXTERNAL_STORAGE` (Hozzáférés az összes fájlhoz): csak így láthatók a rejtett mappák.
- **Nincs internet-engedély**: az app nem tud a hálózathoz csatlakozni.

## Fordítás

A GitHub Actions (`.github/workflows/android-kepnezegeto.yml`) minden push után
lefordítja az aláírt APK-t; a futás oldalán a `kepnezegeto-apk` csomagban letölthető.

Helyben: `gradle assembleRelease` (Gradle 8.11+, JDK 17, Android SDK 35).

Az aláíró kulcs **nincs a repóban** (a repó nyilvános). A workflow a repó
titkos beállításaiból veszi: `KEPNEZEGETO_KEYSTORE_B64` (a kulcsfájl base64-ben) és
`KEPNEZEGETO_KEYSTORE_PASSWORD`. Ha ezek hiányoznak, ideiglenes kulccsal ír alá;
az így készült APK nem települ frissítésként a korábbi fölé.

Minden build ellenőrzi, hogy nem került-e hálózati engedély az APK-ba, és a
naplóba kiírja az engedélyeket, a komponenseket és az aláírás ujjlenyomatát.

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
- **Képarány gomb** (mint a VLC-ben): teljes kép fekete sávokkal → képernyő kitöltése vágással → nyújtás.
- **Dupla koppintás**: 1. kitölti a képernyőt → 2. belenagyít a koppintás helyére →
  3. vissza a teljes képre.
- Forgatás gomb (mint a VLC lakatja): koppintásra álló ↔ fekvő és rögzít, hosszú nyomásra automatikus. Teljes képernyőn és lebegő ablakban látszik, osztott képernyőn nem.
- Diavetítés közben: koppintásra vezérlők (szünet, előző/következő, forgatás),
  húzással lapozás; nagyítás közben is fut tovább.

## Engedélyek

- `MANAGE_EXTERNAL_STORAGE` (Hozzáférés az összes fájlhoz): csak így láthatók a rejtett mappák.
- **Nincs internet-engedély**: az app nem tud a hálózathoz csatlakozni.

## Fordítás

A GitHub Actions (`.github/workflows/android-kepnezegeto.yml`) **aláíratlan** APK-t
fordít, ellenőrzi (nincs hálózati engedély, helyes igazítás), és az
`apk-unsigned/` mappába teszi a branchen.

Az aláírás a saját gépen történik, a kulcs soha nem kerül a GitHubra:

    python3 android-kepnezegeto/tools/sign_apk_v2.py \
        apk-unsigned/kepnezegeto-unsigned.apk release.keystore jelszo.txt kepnezegeto.apk

A szkript (APK Signature Scheme v2) helyességét minden build a hivatalos
`apksigner` eszközzel, eldobható kulccsal ellenőrzi.

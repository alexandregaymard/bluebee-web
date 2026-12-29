# Mes balises

Application Android qui redonne vie aux balises Bluetooth anti-perte Bluebee (X6 Innovations, 2014-2015), dont l'application d'origine n'existe plus. Projet indépendant, sans lien avec la marque.

<p>
<img src="fastlane/metadata/android/fr-FR/images/phoneScreenshots/1.png" width="24%" alt="La liste des balises">
<img src="fastlane/metadata/android/fr-FR/images/phoneScreenshots/2.png" width="24%" alt="La carte de toutes les balises">
<img src="fastlane/metadata/android/fr-FR/images/phoneScreenshots/3.png" width="24%" alt="Les derniers arrêts d'une balise">
</p>

## Ce qu'elle fait

- **Faire sonner** une balise à portée de Bluetooth.
- **Localiser** : dernière position connue de chaque balise et ses 10 derniers arrêts. La balise n'a pas de GPS, c'est la position du téléphone quand il la capte.
- **Surveiller**, écran éteint : une notification quand une balise n'est plus captée depuis 1 min 30, sauf à la maison.
- **Batterie** : alerte quand une balise est à 20 % ou moins.

## Installer

Android 8 ou plus récent.

**Avec F-Droid, pour recevoir les mises à jour**

1. Installez [F-Droid](https://f-droid.org/fr/).
2. Sur le téléphone, ouvrez [ce lien](https://fdroid.link/#https://raw.githubusercontent.com/alexandregaymard/bluebee-web/fdroid/repo?fingerprint=DAC878638AB33DB0BDB9885CF82725C56CE2A1E78993EAB6731B0B8C72639C77), ou scannez le code ci-dessous, puis ajoutez le dépôt.
3. Dans F-Droid, cherchez « Mes balises » et installez-la.

<img src="https://raw.githubusercontent.com/alexandregaymard/bluebee-web/fdroid/qr.png" width="200" alt="QR code du dépôt F-Droid">

**Sans F-Droid** : téléchargez le dernier fichier `.apk` de la [branche telechargement](https://github.com/alexandregaymard/bluebee-web/tree/telechargement). Les mises à jour se font alors à la main.

## Vie privée

Pas de compte, pas de publicité, pas de mesure d'audience. Les positions restent dans le téléphone. Internet ne sert qu'au fond de carte OpenStreetMap, qui reçoit la zone affichée, et à la recherche d'adresse, qui passe par le service d'Android, en général celui de Google.

## Compiler

```
gradle -p android assembleRelease
```

Java 17 et le SDK Android 35 suffisent. L'application n'utilise aucune bibliothèque Android. `android/essai.sh` la teste sur un émulateur avec des balises simulées ; GitHub Actions le lance à chaque modification.

## Protocole des balises

| Fonction | Service | Caractéristique |
|---|---|---|
| Sonner : `02` fort, `00` arrêt. Un ordre dure environ 3 secondes. | 0x1802 | 0x2A06 |
| Batterie, en pourcentage | 0x180F | 0x2A19 |

La balise s'annonce en iBeacon toutes les 1,3 seconde environ. Android ne montre ces annonces qu'aux applications autorisées à accéder à la position exacte. N'écrivez pas dans le service `f000ffc0-0451-4000-b000-000000000000`, qui sert probablement à remplacer son logiciel interne.

## Licence

[GPL 3](LICENSE) ou ultérieure. La carte utilise [Leaflet](https://leafletjs.com) 1.9.4 ([licence BSD](android/app/src/main/assets/leaflet-LICENSE.txt)) et les données © contributeurs [OpenStreetMap](https://www.openstreetmap.org/copyright).

`index.html` est un premier essai web, abandonné : Chrome sur Android ne voit pas ces balises.

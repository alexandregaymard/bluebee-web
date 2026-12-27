# Mes balises

Redonne vie aux balises Bluetooth anti-perte Bluebee (X6 Innovations, 2014-2015).

- `android/` : application Android « Mes balises » (Java, sans bibliothèque Android).
  - Sonnerie : service Immediate Alert (0x1802), caractéristique Alert Level (0x2A06). `02` fort, `01` doux, `00` arrêt.
  - Position : la balise n'a pas de GPS. L'application enregistre celle du téléphone quand il capte la balise.
  - Surveillance : service de premier plan qui écoute écran éteint et alerte après 90 s sans signal.
  - Maison : une balise vue pour la dernière fois près du lieu enregistré ne déclenche pas d'alerte.
  - Batterie : lue à chaque connexion et, pendant la surveillance, deux fois par jour (au plus toutes les heures si l'application est ouverte ou la batterie faible), alerte à 20 % ou moins.
  - Carte : [Leaflet](https://leafletjs.com) 1.9.4 embarqué, fond © contributeurs OpenStreetMap. Les images ne sont chargées que quand la carte est ouverte.
  - `essai.sh` : essai sur émulateur avec une balise simulée, lancé par GitHub Actions.
- `index.html` : premier prototype web. Chrome sur Android ne voit pas ces balises, préférez l'application.

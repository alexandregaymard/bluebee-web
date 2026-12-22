# bluebee-web

Page web qui fait sonner des balises Bluetooth anti-perte Bluebee (2014-2015) depuis Chrome sur Android, grâce à Web Bluetooth.

- `index.html` : toute la page, sans dépendance ni étape de construction.
- Sonnerie : service Immediate Alert (0x1802), caractéristique Alert Level (0x2A06). `02` fort, `01` doux, `00` arrêt.
- La page doit être servie en HTTPS et ouverte directement dans Chrome.
- Les noms donnés aux balises restent dans le navigateur.

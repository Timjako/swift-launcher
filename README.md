# Swift Launcher

Accueil perso pour l'autoradio Android de la Suzuki Swift Sport.

- Page d'accueil : voiture avec éclairage réglable, musique (désactivée pour l'instant), vitesse.
- Page des applications : on glisse vers la gauche, ou on touche le bouton en bas de la barre.
- Barre de gauche : luminosité (avec choix Auto / Jour / Nuit), Car Link, Paramètres, applications.
- Bouton « Ancien accueil » sur la page des applications.

## Installer

Télécharger le fichier depuis Chrome sur l'autoradio :

https://github.com/Timjako/swift-launcher/releases/latest/download/swift-launcher.apk

Puis choisir « Swift Launcher » dans Paramètres > Applications par défaut > Appli d'accueil.
Pour revenir en arrière, cocher de nouveau l'ancien accueil (iCarLauncher).

## Mettre à jour

Sur la page des applications, le bouton « Mettre à jour » vérifie la dernière release, télécharge l'APK et lance l'installation.
Android demande d'autoriser une fois l'installation depuis Swift Launcher.

## Compiler

Chaque modification poussée sur `main` lance la compilation (onglet Actions) et remplace la release `latest`.
Le secret `KEYSTORE_PASSWORD` doit exister dans Settings > Secrets and variables > Actions.

## Musique

Lire le titre et la pochette demande l'accès aux notifications. Google Play Protect bloque les applis qui déclarent cette autorisation quand elles sont installées depuis Chrome (« Appli bloquée pour protéger votre appareil »). La carte musique est donc désactivée. Le code qui la gérait est dans l'historique git (commit `fefa3a2`).

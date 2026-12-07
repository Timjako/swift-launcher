# Swift Launcher

Accueil perso pour l'autoradio Android de la Suzuki Swift Sport.

- Page d'accueil : voiture avec éclairage réglable, musique (désactivée pour l'instant), vitesse.
- Page des applications : on glisse vers la gauche, ou on touche le bouton en bas de la barre.
- Barre de gauche : luminosité (avec choix Auto / Jour / Nuit), puis les raccourcis (Car Link et Paramètres au départ), puis le bouton des applications.
- Bouton Accueil de l'autoradio : il ouvre directement l'accueil d'origine (réglage « Sélection du launcher d'accueil » de l'usine, qui ne propose que les accueils du fabricant). La tuile « Bouton Accueil » active une garde permanente : tant que l'écran est allumé et que l'appli au premier plan est un autre accueil, Swift Launcher se remet devant, en réessayant toutes les 0,7 s sans limite (un retour manqué ne laisse donc jamais l'autre accueil en place). Elle demande « Afficher par-dessus les autres applis » et « Accès aux données d'utilisation » (aucune des deux n'est bloquée par Play Protect). Elle se tait deux heures après « Ancien accueil » (ou jusqu'au retour dans Swift Launcher) et en mode de secours. Seule limite : au-delà de trente relances en vingt secondes, elle souffle vingt secondes. Un service au premier plan la porte, avec une fenêtre invisible d'un pixel qui autorise l'ouverture en arrière-plan ; un réveil toutes les vingt secondes relance le service s'il a été arrêté.
- Déplacer une appli : appui long, puis glisser. Sur une autre appli, elle prend sa place. Rien d'autre ne bouge pendant le glissement (ni la page, ni la grille ; la grille ne défile que si on tient l'appli tout au bord haut ou bas).
- Ajouter un raccourci : glisser une appli sur la barre de gauche, un trait montre où elle se posera (6 raccourcis au maximum, les boutons rétrécissent un peu).
- Déplacer ou retirer un raccourci : appui long dessus, puis le glisser ailleurs dans la barre, ou en dehors de la barre pour le retirer. « Organiser » puis « Tout remettre » rétablit la barre d'origine.
- « Mise à jour », « Démarrage auto », « Ancien accueil » et « Organiser » se rangent à la suite des applis, comme des applis.

## Installer

Télécharger le fichier depuis Chrome sur l'autoradio :

https://github.com/Timjako/swift-launcher/releases/latest/download/swift-launcher.apk

Puis choisir « Swift Launcher » dans Paramètres > Applications par défaut > Appli d'accueil.
Pour revenir en arrière, cocher de nouveau l'ancien accueil (iCarLauncher).

## Mettre à jour

Sur la page des applications, l'icône « Mise à jour » vérifie la dernière release, télécharge l'APK et lance l'installation.
Android demande d'autoriser une fois l'installation depuis Swift Launcher.

## Démarrage automatique

Sur certains autoradios, le système relance son propre accueil à chaque démarrage, même quand un autre est choisi par défaut.
Swift Launcher se remet alors devant tout seul : tout de suite, puis 10 s et 30 s plus tard.
Android l'exige : l'autorisation « Afficher par-dessus les autres applis » doit être donnée une fois.
L'icône « Démarrage auto », à la suite des applis dans la page des applications, ouvre ce réglage, puis sert d'interrupteur.
Elle indique l'heure du dernier démarrage de l'autoradio vu par l'appli. Pour tout couper : retirer l'autorisation dans les réglages d'Android.

## Si l'appli plante

Après deux arrêts en moins de deux minutes, Swift Launcher passe en mode de secours : il rouvre l'ancien accueil au lieu de tourner en boucle.
S'il n'y a aucun autre accueil, un écran simple propose « Réessayer » et « Paramètres ».
Pour reprendre l'ancien accueil à la main : Paramètres > Applications par défaut > Appli d'accueil > iCarLauncher.

## Messages possibles à l'installation

- Chrome : « Ce type de fichier peut endommager votre appareil » : garder le fichier.
- Android : autoriser Chrome à installer des applis inconnues, une seule fois.
- Play Protect : « Cette appli n'a jamais été vue » : choisir « Plus de détails » puis « Installer quand même » (ou « Envoyer pour analyse »).
- Play Protect : « Appli bloquée » : voir plus bas, la compilation vérifie maintenant que l'APK ne déclare aucune des autorisations qui provoquent ce blocage.
- À partir de 2027, Google étend la vérification des développeurs à tous les pays. Les applis non enregistrées restent installables par un parcours avancé (mode développeur, redémarrage, attente de 24 h) ou par ADB.

## Compiler

Chaque modification poussée sur `main` lance trois étapes (onglet Actions) :

1. compilation, puis contrôle de l'APK : signature, et refus si le manifeste contient une autorisation que Play Protect bloque (accès aux notifications, accessibilité, SMS, journal d'appels, administrateur d'appareil) ;
2. essai sur un émulateur Android 13 en 1024x600 : installation, mise en accueil, parcours des écrans, test du mode de secours. Les captures sont dans la pré-version `screens` ;
3. publication de la release `latest`, sauf si le test a trouvé un plantage.
Le secret `KEYSTORE_PASSWORD` doit exister dans Settings > Secrets and variables > Actions.

## Musique

Lire le titre et la pochette demande l'accès aux notifications. Google Play Protect bloque les applis qui déclarent cette autorisation quand elles sont installées depuis Chrome (« Appli bloquée pour protéger votre appareil »). La carte musique est donc désactivée. Le code qui la gérait est dans l'historique git (commit `fefa3a2`).

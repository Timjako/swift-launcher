# Swift Launcher

Accueil perso pour l'autoradio Android de la Suzuki Swift Sport.

- Page d'accueil : voiture en 3D (un doigt sur la carte la fait tourner, sans jamais changer de page ; un appui l'ouvre en page entière), lecteur de musique, vitesse (toucher la carte de vitesse ouvre les trajets).
- Page des applications : on glisse vers la gauche, ou on touche le bouton en bas de la barre.
- Barre de gauche : luminosité (avec choix Auto / Jour / Nuit), puis les raccourcis (Car Link et Paramètres au départ), puis le bouton des applications.
- Bouton Accueil de l'autoradio : il ouvre directement l'accueil d'origine (réglage « Sélection du launcher d'accueil » de l'usine, qui ne propose que les accueils du fabricant). La tuile « Bouton Accueil » active une garde permanente : tant que l'écran est allumé et que l'appli au premier plan est un autre accueil, Swift Launcher se remet devant, en réessayant toutes les 0,7 s sans limite (un retour manqué ne laisse donc jamais l'autre accueil en place). Elle demande « Afficher par-dessus les autres applis » et « Accès aux données d'utilisation » (aucune des deux n'est bloquée par Play Protect). Il n'y a aucun minuteur : elle ne se tait que quand tu ouvres « Ancien accueil » (jusqu'au prochain appui sur Home, au retour dans Swift Launcher ou au prochain démarrage), sur l'écran des applis récentes de l'accueil d'origine, et en mode de secours (trente minutes). Un service au premier plan la porte, avec une fenêtre invisible d'un pixel qui autorise l'ouverture en arrière-plan ; un réveil toutes les vingt secondes relance le service s'il a été arrêté.
- Déplacer une appli : appui long, puis glisser. Sur une autre appli, elle prend sa place. Rien d'autre ne bouge pendant le glissement (ni la page, ni la grille ; la grille ne défile que si on tient l'appli tout au bord haut ou bas).
- Ajouter un raccourci : glisser une appli sur la barre de gauche, un trait montre où elle se posera (6 raccourcis au maximum, les boutons rétrécissent un peu).
- Déplacer ou retirer un raccourci : appui long dessus, puis le glisser ailleurs dans la barre, ou en dehors de la barre pour le retirer. « Organiser » puis « Tout remettre » rétablit la barre d'origine.
- « Trajets », « Mise à jour », « Démarrage auto », « Bouton Accueil », « Ancien accueil » et « Organiser » se rangent à la suite des applis, comme des applis.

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
Swift Launcher se remet alors devant tout seul, tout de suite, puis la garde le maintient devant.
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

1. compilation, tests du moteur de trajets, puis contrôle de l'APK : signature, et refus si le manifeste contient une autorisation que Play Protect bloque (accès aux notifications, accessibilité, SMS, journal d'appels, administrateur d'appareil) ;
2. essai sur un émulateur Android 13 en 1024x600 : installation, mise en accueil, parcours des écrans, glisser-déposer, garde du bouton Accueil, un trajet simulé par faux GPS, une annonce de musique, test du mode de secours. Les captures sont dans la pré-version `screens` ;
3. publication de la release `latest`, sauf si le test a trouvé un plantage.
Le secret `KEYSTORE_PASSWORD` doit exister dans Settings > Secrets and variables > Actions.

## Trajets

Un service au premier plan écoute le GPS de l'autoradio, même quand une autre appli est devant (navigation, CarPlay). Un trajet commence quand la voiture roule sur trois positions de suite (6 km/h ou plus). Il se termine après cinq minutes sans mouvement ; un arrêt plus court (feu, courses éclair) reste dans le même trajet. Les trajets de moins de 100 m ne sont pas gardés. L'enregistrement est écrit sur l'autoradio toutes les 15 secondes : une coupure de courant ne perd pas le trajet, il reprend ou se termine au redémarrage.

L'écran « Trajets » (tuile à la suite des applis, ou toucher la carte de vitesse) montre le temps et la distance totaux, le dénivelé cumulé, le nombre de trajets et l'historique. Un trajet s'ouvre sur son tracé (de bleu à ambre selon la vitesse), la courbe de vitesse, la durée, le temps en mouvement, la vitesse moyenne et maximale, le dénivelé. Le réglage permet de passer en miles, d'effacer l'historique et de compter ou non ce que l'accueil d'origine avait déjà enregistré (476,4 km, 14 h 48, 37 trajets au 7 décembre 2026). Les trajets déjà faits restent dans l'accueil d'origine : ses données ne sont pas lisibles depuis une autre appli.

Le calcul (départ, arrêt, distance, dénivelé lissé) est dans `TripEngine.kt`, sans dépendance à Android ; `TripEngineTest.kt` le vérifie à chaque compilation avec des trajets simulés.

## Musique

Lire le titre et la pochette demande l'accès aux notifications, que Google Play Protect bloque quand l'appli est installée depuis Chrome. La carte fonctionne donc sans :

- les boutons précédent, lecture/pause et suivant envoient les touches multimédia d'Android à l'appli qui joue (sans autorisation) ; si rien ne joue deux secondes après « lecture », la touche est envoyée directement à l'appli choisie ;
- « en lecture » vient de l'état audio du système ;
- toucher la carte ouvre l'appli de musique choisie (« Changer » pour en prendre une autre) ;
- le titre et l'artiste s'affichent quand l'appli les annonce : Spotify après avoir activé « État de l'appareil » dans ses réglages, et la plupart des lecteurs de fichiers musicaux. Les autres applis n'annoncent rien : la carte montre alors leur nom.

L'ancienne version, avec accès aux notifications, est dans l'historique git (commit `fefa3a2`).

## Voiture en 3D

Le modèle de la Swift Sport (`app/src/main/assets/swift_sport.glb`, 710 000 triangles, intérieur compris) est affiché avec Filament dans la carte de la voiture.
Les gestes sont les mêmes dans la carte et en page entière, et ne changent jamais de page :
- un doigt : la voiture tourne, sans changer la hauteur de la caméra (avec un peu d'élan) ;
- deux doigts qui montent ou descendent : la caméra monte ou descend, sans tourner ;
- deux doigts qui se pincent ou s'écartent : zoom.

Un appui sur la voiture l'ouvre en page entière (bouton rond en haut à gauche, ou Retour, pour la fermer).
Un appui sur une portière l'ouvre ou la ferme. Quand une portière est ouverte, un appui sur son siège place la caméra à la première personne, assis côté conducteur ou côté passager : un seul doigt dirige la tête dans tous les sens, le pincement change le champ de vision. Retour fait sortir du siège, puis fermer la page.
Les appuis sont calculés sur le modèle (`CarRig.kt`, testé en JVM) : rayon depuis le doigt contre des boîtes autour des portières et des sièges.
Le rendu ne dessine que quand la voiture bouge, pour ne pas charger la puce de l'autoradio.
Si la 3D ne peut pas démarrer (pas d'OpenGL ES 3, ou deux démarrages de suite sans une seule image), le dessin d'origine reste à l'écran, jusqu'à la version suivante.
L'éclairage de studio (`studio_ibl.ktx`) est fabriqué avec l'outil cmgen de Filament à partir d'une image HDR synthétique.
La lumière principale suit la caméra, pour que le côté visible soit toujours éclairé.
Le post-traitement de Filament (FXAA, étalonnage, passe finale du mode translucide, MSAA) est coupé : leurs shaders ne compilent pas sur certains pilotes, et Filament arrête alors l'appli net. Le fond transparent vient de la surface et d'un effacement à alpha 0. Il n'y a donc pas d'anti-crénelage.
Sur l'émulateur du CI (rendu logiciel), la première image met plusieurs minutes à sortir, le temps de compiler les shaders ; le dessin d'origine reste visible jusque-là.

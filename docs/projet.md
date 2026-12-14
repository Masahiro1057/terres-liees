# Cahier des charges – Addon MineColonies « Villages autonomes »

Ce document est la référence du projet. Claude Code doit le lire avant toute tâche importante.

## 1. Règles de travail pour Claude Code

- Répondre toujours en français. Le développeur débute en Java et en modding : expliquer simplement ce qui est fait et pourquoi.
- Travailler uniquement sur la **phase en cours** (voir section 3). Ne pas coder en avance des systèmes des phases suivantes.
- Distinguer ce qui est **décidé** (à implémenter) de ce qui est **idée à valider** (ne pas coder sans accord).
- Avancer par petites étapes testables : après chaque étape, le jeu doit se lancer avec `runClient`.
- Demander avant d'ajouter une nouvelle dépendance (mod, librairie) dans `build.gradle`.
- Tout réglage d'équilibrage (prix, limites, pourcentages) va dans la configuration du mod, jamais en dur dans le code.
- Les calculs lourds ne tournent jamais à chaque tick (voir section 5, Performance).

## 2. Contraintes techniques

| Élément | Choix |
| --- | --- |
| Minecraft | 1.21.1 (ne pas changer) |
| Loader | NeoForge, plugin ModDevGradle |
| Java | 21 |
| Type de mod | Addon de MineColonies (s'appuie sur ses PNJ, bâtiments et métiers) |
| Dépendances actuelles | MineColonies 1.1.1300, Structurize 1.0.822, BlockUI 1.0.211, MultiPiston 1.2.58, Domum Ornamentum 1.0.231 (via Curse Maven) |
| Modèles 3D | Blockbench, animations avec GeckoLib (plus tard) |
| Époque | Jusqu'au 19e siècle maximum (révolution industrielle comme dernier âge) |

Mods compagnons prévus (ajoutés seulement dans la phase qui en a besoin) : AstikorCarts Redux, Tectonic, Biomes O' Plenty, Cold Sweat, Serene Seasons, Create, Farmer's Delight, Ice and Fire (version communautaire), Epic Fight, un mod de meubles (Handcrafted ou Macaw's Furniture).

## 3. Phases de développement

Chaque phase doit donner une version jouable. On ne passe à la phase suivante que quand tous les critères de fin sont validés en jeu.

### Phase 1 – Préparation ✅ TERMINÉE

- Environnement NeoForge 1.21.1 + Java 21 + IntelliJ installé.
- MineColonies et ses 4 dépendances ajoutés, le jeu se lance.

### Phase 2 – Cœur économique ✅ TERMINÉE

**Objectif** : chaque village a une économie chiffrée (trésor, production, PIB) et le joueur peut commercer avec lui.

Étapes, dans l'ordre :

1. ✅ **Renommer le mod** : remplacer `examplemod` par l'identifiant définitif du mod partout (gradle.properties, packages, métadonnées). Déclarer MineColonies comme dépendance dans les métadonnées.
2. ✅ **Modèle de données d'un village économique** : trésor (nombre), stocks de ressources, liste de productions, spécialité. Sauvegarde dans les données du monde (pas d'entités).
3. ✅ **Ressources selon le biome** : à la création, le village analyse les biomes et blocs autour de lui et en déduit ses ressources (marche avec n'importe quel mod de biomes).
4. ✅ **Spécialisation** : chaque village a une spécialité de production (bois, minerais, etc.) et des niveaux qui débloquent des échanges :
   1. ressources brutes ;
   2. objets fabriqués ;
   3. livres enchantés et objets avancés.
   - Spécialités de départ : bois, minerais, pêche, construction (sable, gravier). Agriculture et élevage plus tard.
   - Choix automatique : on additionne l'abondance des ressources naturelles de chaque spécialité, multipliée par un coefficient réglable par spécialité (par exemple pêche ×0,25, minerais ×4) ; la spécialité au plus fort total l'emporte.
   - Niveaux selon le nombre d'habitants, paliers réglables dans la configuration.
5. ✅ **Production réelle** : un village ne vend que ce qu'il a réellement produit.
   - Production selon les ouvriers : une fois par jour, chaque ouvrier d'un métier lié (bûcheron, mineur, pêcheur, carrier…) ajoute aux stocks une quantité réglable, prise parmi les ressources naturelles du village.
   - Outil obligatoire : sans l'outil de son métier dans son inventaire, l'ouvrier ne produit rien. Bonus selon la qualité (bois/or ×0,75, pierre ×1, fer ×1,25, diamant/netherite ×1,5).
   - Nourriture : production proportionnelle à la satiété MineColonies (100 % à partir de 10 sur 20, plancher de 25 %, rien si affamé).
   - Les quantités doivent rester proches de ce qu'un vrai ouvrier récolte.
6. ✅ **Monnaie virtuelle et trésor** : entre villages, la monnaie est un nombre. Le trésor monte à la vente, baisse à l'achat. Les vraies émeraudes n'apparaissent que dans les échanges avec le joueur.
7. ✅ **PIB et impôts** : PIB = valeur de la production par jour de jeu. Les impôts (petit pourcentage du PIB) donnent un revenu de base. Calcul une fois par jour de jeu.
8. ✅ **Salaires** : chaque villageois touche un salaire du trésor selon son métier et son expérience, paie logement et nourriture, dépense le reste. Calcul une fois par jour de jeu, sans pièces dans l'inventaire.
9. ✅ **Prix intérieur et prix d'export** : un producteur vend moins cher au trésor de son village ; le village revend plus cher à l'étranger. La différence fait la marge du trésor. Prix intérieur jamais trop bas.
   - Prix intérieur et prix d'export : pourcentages réglables de la valeur de base (par défaut 80 % avec un plancher à 50 %, et 120 %) ; le prix d'export n'est jamais sous le prix intérieur.
   - Les producteurs sont payés à la production, à la place d'un salaire fixe : le prix intérieur est appliqué une seule fois sur la valeur totale de la production du jour (pas objet par objet, pour éviter les pertes d'arrondi), puis réparti entre les producteurs selon ce qu'ils ont produit.
   - Revenu minimum par jour pour chaque producteur, réglable (par défaut 8), versé même à un producteur qui n'a rien produit.
10. ✅ **Offre et demande** : les prix varient selon les stocks et la demande.
    - Demande = ventes du village (aux autres villages, puis au joueur au comptoir), lissées sur quelques jours.
    - Le stock est comparé à un stock de référence (quelques jours de demande, avec un minimum) : prix ×1,5 si le stock est vide, ×1 au stock de référence, jusqu'à ×0,5 quand le stock s'entasse. Tous ces chiffres sont réglables.
    - Le prix d'export et le prix intérieur varient tous les deux, donc la paie des producteurs aussi ; le prix intérieur ne descend jamais sous son plancher et le prix d'export reste au-dessus du prix intérieur.
11. ✅ **Comptoir de commerce** : premier bâtiment de l'addon, où le joueur commerce avec le village.
    - ✅ 11a : vrai bâtiment MineColonies (niveaux 1 à 5, sans ouvrier) dans le style « Terres Liées », avec des plans provisoires générés par script (à remplacer par des plans scannés avec Structurize). Le niveau donne la capacité d'accueil de marchands (réglable, par défaut 1, 2, 4, 6, 8), affichée dans la fenêtre du bâtiment et dans `/terresliees village <village> info`. Les vrais marchands viendront aux phases 3 et 4.
    - ✅ 11b : écran de commerce (bouton « Commerce » de la fenêtre du comptoir), où le joueur achète et vend les ressources du village contre de vraies émeraudes. Toutes les valeurs sont réglables :
      - Le village vend à son prix d'export et achète à son prix intérieur, avec l'offre et la demande de l'étape 10. Les achats du joueur comptent dans la demande.
      - Prix calculé lot par lot (5 par défaut) : chaque lot acheté coûte un peu plus cher, chaque lot vendu rapporte un peu moins. L'écran affiche le total exact avant validation ; le serveur recalcule tout et refuse si le prix a changé.
      - Taux de change : 1 émeraude = 10 unités du trésor. Ce qui ne fait pas une émeraude entière reste en crédit du joueur dans ce village, utilisé en premier au prochain achat.
      - Limites : le village garde 10 % de chaque stock ; chaque joueur achète au maximum 25 % du stock d'une ressource par jour ; le village n'achète que tant qu'il garde 50 % de son trésor du début de la journée (jamais négatif).
      - Le village n'achète que ses propres ressources (stock, production, terres) et les objets dont la valeur est configurée explicitement ; jamais les objets qui n'ont que la valeur par défaut, ni les émeraudes.
12. ✅ **Contrôle anti-bug** : le PIB calculé par la production doit être égal au PIB calculé par les revenus (salaires + bénéfices + revenus du trésor). Afficher un avertissement dans les logs si les deux diffèrent.
    - Contrôle une fois par jour de jeu (et avec `/terresliees runday`), écart toléré 0 (tout est en nombres entiers). Les jours manqués sont rejoués un par un, en entier.
    - PIB par les revenus = revenu des producteurs (paie de production due, payée ou non, aide au revenu minimum comprise) + marge du trésor (valeur de ce qui est entré en stock − prix d'achat par la règle du prix intérieur − aides au revenu minimum). Chaque terme vient d'un mouvement enregistré dans la journée, aucun n'est calculé comme « le reste ».
    - Restent hors du PIB, comme des transferts : impôts, salaires des métiers non producteurs, loyer, nourriture et dépenses des ménages, échanges avec le joueur et entre villages.
    - Résultat dans `/terresliees village <village> info` (OK ou écart), avertissement WARN dans les logs en cas d'écart.

**Critères de fin de phase 2** :

- [x] Une commande de debug affiche le trésor, les stocks, la spécialité et le PIB d'un village.
- [x] Le trésor évolue correctement sur plusieurs jours de jeu.
- [x] Le joueur peut acheter et vendre au comptoir contre des émeraudes.
- [x] Les deux calculs du PIB donnent le même résultat.
- [x] Tous les réglages sont dans la configuration.

### Phase 3 – Monde vivant

**Objectif** : les villages ont des dirigeants, une population qui vit et se déplace, et des relations entre eux.

1. Gouverneurs : traits de 0 à 100 (ambition, prudence, générosité, agressivité), une priorité (richesse, puissance, savoir, bien-être), une mémoire des relations, vieillissement et successeur.
2. Âge des villageois : environ 60 ans de jeu (1 an = 10 jours Minecraft), trois âges (enfant, adulte, ancien), immortalité possible en configuration.
3. Bien-être : nourriture, logement, sécurité, travail, salaire.
4. Migrations : départ si bien-être trop bas, petite chance de départ même en village stable, arrivée par l'auberge (qui devient le point d'arrivée des migrants), génétique simple (traits hérités).
5. Relations : jauge par paire de villages (allié, neutre, tendu, embargo, conflit), réputation du joueur auprès de chaque village.
6. Décisions par règles à scores (pas de vraie IA), personnalités du chef (loyal, opportuniste, prudent).
7. Contrats d'approvisionnement à durée fixe, avec pénalités en cas de rupture.
8. Journaux et messagers : nouvelles retardées selon la distance, journal quotidien à l'auberge ou au comptoir.
9. Limites de croissance : freins naturels + plafond configurable (hameau 30, bourg 80, ville 150 habitants).
10. Autonomie ou commerce :
    - Un village cherche d'abord à couvrir ses besoins de base (forgeron pour les outils, fermes pour la nourriture).
    - L'autonomie coûte des ouvriers et des ressources ; acheter à un voisin spécialisé revient souvent moins cher.
    - Un gouverneur prudent vise l'autonomie, un commerçant mise sur les échanges.

**Critères de fin** : deux villages commercent entre eux par contrat, leurs relations évoluent, des villageois migrent de l'un à l'autre.

### Phase 4 – Transport

**Objectif** : les marchandises voyagent réellement.

1. Caravanes avec AstikorCarts Redux, marchand + 1 ou 2 gardes selon la valeur.
2. Routes calculées une fois par A*, gardées en mémoire.
3. Simulation hors chunks chargés : position calculée selon le temps écoulé, équipage et cargaison sauvegardés, réapparition quand le joueur approche. Ne pas forcer le chargement des chunks.
4. Routes vivantes : compteur de passages par bloc, herbe → chemin de terre → gravier → pavés ; une route abandonnée se recouvre d'herbe.
5. Attaques de caravanes : blessure ou capture, rançon (payer, sauvetage, abandon).
6. Ports et bateaux : modèle 3D sans interaction en mer, interaction au port seulement, route maritime A* par l'eau.
7. Naufrages : risque selon tempête, distance et niveau de navigation du capitaine ; épave réelle avec coffres et noyés ; quête de récupération.
8. Distance entre villages : 500 à 1 500 blocs, configurable (1 000 à 1 500 avec Tectonic).

**Critères de fin** : une caravane et un bateau livrent des marchandises entre deux villages, y compris quand le joueur est loin.

### Phase 5 – Exploration et combat

1. Explorateurs : carte des villages connus, vide au départ.
2. Cartographes : vente et échange de cartes.
3. Aventuriers : exploration des structures (y compris d'autres mods), butin, risque de mort.
4. Mercenaires : vétérans à louer.
5. Guilde de héros et boss.
6. Tableau de quêtes tiré des événements réels.
7. Combat avec Epic Fight pour les PNJ (vérifier la version 1.21.1).
8. Conflits par étapes : menaces et embargo, raids, attaques. Combat simulé quand le joueur est loin, réel quand il est présent.
9. Taille des armées : environ 20 % de la population ; 60 combattants maximum quand le joueur est présent.
10. Stratèges : talent aléatoire, bonus plafonné à 20-30 %.
11. Alliances, médiation par le joueur.
12. Cérémonies : cortège de deuil, parade de victoire ; simple message si le joueur est absent.
13. Ressources cachées et prospecteurs :
    - Le village connaît ses ressources naturelles, mais le joueur ne les voit pas directement. Il les découvre par ce que le village produit et vend, par le journal, ou en achetant l'information à un cartographe ou un explorateur.
    - Avant de fonder sa colonie, le joueur peut engager contre des émeraudes un prospecteur dans un village voisin pour analyser l'endroit choisi.
    - Après quelques jours de jeu, rapport plus ou moins précis selon l'expérience du prospecteur ; un bon prospecteur coûte plus cher. Cela crée un premier lien commercial avec ce village.
    - Option de configuration pour masquer les ressources aux joueurs non opérateurs ; la commande de debug reste disponible pour les opérateurs.

### Phase 6 – Spécialisations et identité

1. Mines : 1 mineur de plus par niveau (3-4 max), rôles (creuser, étayer, transporter), effondrements, trois-huit au niveau maximum.
2. Villages d'enchanteurs et forgerons légendaires.
3. Farmer's Delight : vraies cultures et vrais plats.
4. Mobilier utilisé par les villageois.
5. Origines des villages (Japon féodal, médiéval européen, etc.) liées au biome.
6. Climat par biome (Serene Seasons, Cold Sweat), catastrophes rares, épidémies rares.
7. Intendant (bras droit) qui place les bâtiments selon des objectifs, avec veto du joueur.

### Phase 7 – Âge industriel et créatures

1. Arbre technologique : artisanat puis âge industriel avec Create (plans tout faits).
2. Trains de voyageurs et de marchandises, jauge d'attrait touristique.
3. Dragons d'Ice and Fire, œufs de dissuasion, maîtres dragons (joueurs uniquement).
4. Village des Myrmex (origine rare, tactiques souterraines).
5. Dialogues des villageois : répliques à trous + mémoire, puis option IA locale (Ollama sur un PC du réseau, répliques de secours).

### Plus tard (phase à définir)

Décidé, mais pas encore placé dans une phase : ne pas coder avant d'avoir choisi la phase.

**Stocks et coffres**

- Loin du joueur, les stocks restent des chiffres dans la fiche du village.
- Quand le joueur s'approche et que le village se charge, une partie des stocks est versée dans les vrais coffres de l'entrepôt. Le comptoir puise dans les chiffres pour rester cohérent.
- Usure des outils, pour que la demande d'outils ne s'arrête jamais.

**Changement de spécialité**

- Raisons : épuisement de la ressource, marché saturé chez les voisins, choix du gouverneur, découverte d'un gisement ou nouvel âge technologique.
- Délai minimum d'environ une saison de jeu entre deux changements, et un coût de reconversion.

**Impôts prélevés sur les revenus**

- Aujourd'hui (étape 7), les impôts du jour (un pourcentage du PIB) sont déposés dans le trésor sans être pris à personne : c'est de l'argent créé.
- Plus tard, ils devront être prélevés sur les revenus (par exemple sur la paie des producteurs et les salaires), pour devenir un vrai transfert. Le contrôle du PIB (étape 12) les laisse déjà de côté, comme un transfert : il n'aura pas à changer.

## 4. Idées à valider (ne pas coder sans accord)

- Monnaies locales avec taux de change.
- Navires physiques avec Valkyrien Skies.
- Âge militaire moderne et âge spatial (Ad Astra) : réservés à une éventuelle suite.

## 5. Performance

- Tout ce qui est loin du joueur est simulé en chiffres, sans entités.
- Économie recalculée une fois par jour de jeu ; diplomatie toutes les quelques minutes.
- Routes calculées une seule fois puis mises en cache.
- Nombre maximum de villages actifs configurable.
- Sauvegarde visée : quelques dizaines de Ko par village.
- Machine de test : Ryzen 5 5600X, RTX 4060, 32 Go de RAM, 8 à 10 Go alloués au jeu.

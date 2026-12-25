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

### Phase 3 – Monde vivant ✅ TERMINÉE

**Objectif** : les villages ont des dirigeants, une population qui vit et se déplace, et des relations entre eux.

Principes : tout est en données dans la fiche du village, calculé une fois par jour de jeu, règles dans des classes séparées testées par GameTests, tous les chiffres dans la configuration. Les étapes qui modifient de vrais villageois MineColonies (4 et 10b) viennent après des étapes « décision seule » et sont désactivables en configuration (activées par défaut).

1. ✅ **Gouverneur (fiche)** : chaque village a un gouverneur, tiré au hasard à sa création (bornes réglables) : nom, traits de 0 à 100 (ambition, prudence, générosité, agressivité), une priorité (richesse, puissance, savoir, bien-être) et une personnalité (loyal, opportuniste, prudent) déduite des traits. Affiché et modifiable par commande de debug. Pas encore d'effet sur le jeu.
2. ✅ **Calendrier et succession** : 1 an = 10 jours Minecraft (réglable). Le gouverneur commence adulte (25 à 45 ans, réglable), vieillit, et entre dans la tranche de risque de mort de vieillesse à partir de 60 ans (réglable), comme les villageois : 0,25 % de chance par jour à 60 ans, +0,1 % par an au-delà (réglable), soit environ 70 ans de moyenne. Son successeur hérite de ses traits à une variation près (génétique simple). Immortalité possible en configuration.
3. ✅ **Âge des villageois (données)** : MineColonies ne connaît pas les années, donc l'âge est suivi par l'addon (date de naissance de chaque villageois ; âge tiré au hasard pour ceux qui existent déjà). Trois âges : enfant, adulte, ancien. Les anciens produisent moins (coefficient réglable).
4. ✅ **Mort de vieillesse** : à partir de 60 ans (réglable), chance de mourir chaque jour ; le villageois est retiré par MineColonies et son épargne revient au trésor. Activée par défaut, désactivable en configuration.
5. ✅ **Bien-être** : score de 0 à 100 par village, calculé chaque jour, à partir des besoins concrets : nourriture, logement, emploi, santé et sécurité, salaire par rapport aux dépenses (poids réglables).
   - Cinq jauges de 0 à 100, calculées chaque jour après la paie : *nourriture* (satiété moyenne, pleine à la satiété « bien nourri ») ; *logement* (part des habitants logés) ; *santé et sécurité* (moyenne de la part des habitants non malades et de la protection : gardes comparés à 10 pour 100 habitants, réglable) ; *emploi* (part des adultes qui ont un métier) ; *salaires* (paie moyenne par adulte au dernier jour de paie, pleine à 200 % du loyer + nourriture, réglable).
   - Score = moyenne pondérée des jauges (poids égaux par défaut, réglables). Villages de test : pas de bien-être.
6. ✅ **Relations et réputation** : jauge de −100 à +100 par paire de villages, avec 5 états selon des seuils réglables (allié, neutre, tendu, embargo, conflit) ; retour lent vers neutre ; l'embargo bloque les échanges entre les deux villages. Réputation du joueur auprès de chaque village.
   - **Villages connus** : dès sa création, un village connaît automatiquement ses 2 ou 3 voisins les plus proches dans un rayon réglable, pour commercer et évoluer sans attendre. La découverte de villages plus lointains viendra plus tard avec les explorateurs et les caravanes.
   - Réglages par défaut : allié à partir de +50, tendu à −20 ou moins, embargo à −50 ou moins, conflit à −80 ou moins ; retour vers neutre d'1 point tous les 3 jours (réglable : `relations.decayIntervalDays`, décidé à l'étape 13 ; c'était 1 point par jour) ; +1 par échange entre deux villages qui se connaissent ; les 3 voisins les plus proches à moins de 2000 blocs, connus dans les deux sens. Deux villages qui ne se connaissent pas peuvent échanger (pas de blocage), sans se rencontrer pour autant.
   - Réputation du joueur : de −100 à +100 par village, +1 point par tranche de 8 émeraudes de valeur échangées au comptoir de ce village (par échange, arrondi vers le bas).
7. ✅ **Contrats d'approvisionnement** à durée fixe, entre villages qui se connaissent : vendeur, acheteur, ressource, quantité par jour, prix fixé à la signature, durée, pénalité. Exécutés chaque jour par `VillageTrade` (sans créer d'argent) ; en phase 3 la livraison est immédiate (ou retardée selon la distance), les vraies caravanes viendront en phase 4. Défaut de livraison ou de paiement : pénalité et baisse de la relation ; défauts répétés : rupture. Les villages de test peuvent signer des contrats et avoir des relations (pas d'âges, de migrations ni de bien-être).
   - **Deux types de contrats** (même modèle) :
     - *Contrat continu* : livraison chaque jour pendant une durée en jours. Il peut être un *échange mutuel* (ressource A contre ressource B, seule la différence de valeur est payée, en argent du trésor entre villages) : tout ou rien chaque jour.
     - *Commande directe* : une quantité totale, livrée tout de suite autant que possible puis chaque jour jusqu'à être complète. Elle ne prend pas le stock réservé aux contrats continus (leur quantité d'un jour), n'occupe pas de place de marchand, et se ferme sans pénalité si elle n'est pas complète après 10 jours (réglable).
   - **Places de marchands** (`contracts.requireMerchantSlot`, activé par défaut, ignoré pour les villages de test) : 1 place au comptoir de l'acheteur pour un contrat continu, 1 place dans chaque comptoir pour un échange mutuel, aucune pour une commande directe.
   - **Prix** fixé à la signature (par défaut le prix d'export du vendeur ce jour-là).
   - **Défauts** : le vendeur livre ce qu'il a (livraison partielle) ; si l'acheteur ne peut pas payer, rien n'est livré. La partie en défaut paie une pénalité de 25 % (réglable) de la valeur manquée, dans la limite de son trésor (jamais de trésor négatif), et la relation perd 5 points. Rupture après 3 jours de défaut de suite : −15. Fin normale : +5. Une annulation par une partie compte comme une rupture. Un embargo ou un conflit met fin au contrat sans pénalité.
   - **Plafond de gain de relation** : une paire de villages gagne au plus +2 points par jour grâce aux échanges (contrats compris), quel que soit le nombre d'échanges (réglable). Les pertes, ruptures et fins de contrat ne sont pas plafonnées.
   - **Choix manuel du partenaire au comptoir** : le joueur peut choisir directement un village partenaire connu dans l'interface du comptoir, pour lui proposer ou lui attribuer un contrat d'approvisionnement. Ce contrat occupe l'une des places de marchands du comptoir.
8. ✅ **Décisions des gouverneurs** par règles à scores (pas de vraie IA) : chaque jour, un gouverneur repère ses manques, choisit le meilleur partenaire parmi les villages connus (spécialité, prix, relation, distance, personnalité) et propose un contrat, que l'autre accepte selon ses propres scores. Découpage :
   - ✅ **8a, besoins et surplus** : besoins de base réglables (catégorie d'objets et stock visé par habitant) ; manque = stock visé − stock ; surplus = stock − stock visé − réserve de prudence − stock réservé aux contrats. Pas encore de consommation : elle arrive à l'étape 9 (les contrats s'arrêtent quand le stock visé est atteint).
   - ✅ **8b, décisions des gouverneurs** (villages autonomes) : au plus 1 nouvelle proposition par village et par jour. Choix du type : *échange mutuel* si les manques sont croisés (chacun a en surplus ce dont l'autre manque) ; *commande directe* si le manque est petit ou s'il n'y a pas de place de marchand libre ; sinon *contrat continu*. Quand un comptoir a au moins 2 places, les contrats IA en laissent toujours 1 libre pour le joueur. Un gouverneur *prudent* refuse les partenaires à relation négative, donne un gros bonus aux alliés et signe des contrats plus courts et plus petits avec les neutres. Pas de rupture volontaire par l'IA à cette étape. Ordre des besoins : nourriture d'abord pour la priorité bien-être, le plus gros manque sinon ; un gouverneur « richesse » cherche d'abord à vendre un surplus. Note du partenaire : prix (×2 pour un opportuniste), relation (×2 pour un loyal, plus un bonus pour un partenaire actuel), distance, bonus si sa terre offre la ressource, bonus aux alliés pour un prudent. Prix : prix intérieur du donneur plus la part de l'écart jusqu'au prix d'export donnée par son ambition. Durée : de 20 jours (prudence 0) à 5 jours (prudence 100). Les livraisons déjà prévues par contrat comptent dans le manque, pour ne pas signer deux fois pour le même besoin.
   - ✅ **8c, bras droit** (colonie du joueur) : mêmes calculs, mais il ne signe rien seul ; propositions en attente (au plus 1 recommandation par jour, et les offres des gouverneurs IA), acceptées ou refusées par commande, expirées après 3 jours (réglable) ; les responsables de la colonie reçoivent un message pour chaque nouvelle proposition. Son conseil dépend de ses traits (prudent ou bien-être : produire soi-même ; opportuniste ou richesse : importer). À l'acceptation, le partenaire IA répond de nouveau (stocks et trésor ont pu changer). Refuser ne coûte rien. Délégation par village (désactivée par défaut) : le bras droit décide alors seul, comme un gouverneur. L'interface viendra plus tard (comptoir ou hôtel de ville).
   - **Drapeau `autonomous`** dans la fiche du village : une vraie colonie est par défaut celle d'un joueur (bras droit), un village de test est autonome ; modifiable par commande. Les villages générés en phase 4 seront autonomes.
9. **Autonomie ou commerce** :
    - Un village cherche d'abord à couvrir ses besoins de base (forgeron pour les outils, fermes pour la nourriture).
    - L'autonomie coûte des ouvriers et des ressources ; acheter à un voisin spécialisé revient souvent moins cher.
    - Un gouverneur prudent vise l'autonomie, un commerçant mise sur les échanges.
    - Colonie du joueur : on ne pose jamais de bâtiments à sa place ; on ajuste seulement les importations et les réserves.
    - Villages autonomes (dirigés par l'IA) : ils lancent eux-mêmes leurs ordres de construction et d'amélioration MineColonies (chantiers autonomes) selon leurs ressources et leur trésor. Colonie du joueur ou village autonome : drapeau `autonomous` de la fiche du village (décidé à l'étape 8).
    - Découpage :
      - ✅ **9a, consommation quotidienne** : chaque jour, chaque village consomme dans son stock virtuel 1 nourriture et 0,2 bûche par habitant, et 0,02 outil par producteur (réglable, décimales reportées d'un jour à l'autre en millièmes ; le plus gros stock de la catégorie d'abord). Ce qui manque est noté (pénurie, jours de suite). La part de nourriture disponible plafonne la jauge « nourriture » du bien-être des villages autonomes ; pas de mort de faim pour l'instant. **Colonie du joueur** : ses citoyens mangent et usent leurs outils pour de vrai quand la colonie est active ; elle ne consomme donc dans son stock virtuel que les jours où sa colonie est inactive, et sa jauge « nourriture » reste celle de MineColonies (pas de fausse famine, pas de double comptage).
      - ✅ **9b, arbitrage autonomie ou commerce** (villages autonomes) : face à un manque, note « produire soi-même » (prudence, pénurie qui dure, trésor confortable, bâtiment améliorable) contre note « importer » (ambition, bon partenaire, trésor) ; le résultat est un contrat ou un projet d'amélioration enregistré. Un bâtiment ne peut pas dépasser le niveau du bâtisseur : sinon le projet est d'abord l'amélioration de la cabane du bâtisseur. Chaque niveau de bâtiment au-dessus de 1 donne +25 % de production à ses travailleurs. Le bras droit peut aussi conseiller d'améliorer un bâtiment. Valeurs par défaut : produire = prudence + 10 par jour de pénurie (10 jours au plus) + 20 si le trésor a 500 ; importer = ambition + 20 si un partenaire vend ; produire l'emporte si sa note est plus haute, ou si personne ne vend. Pendant le projet, le gouverneur n'achète plus que le manque immédiat, par commande directe. Bâtiments par défaut : pêcheur pour la nourriture, bûcheron pour le bois (seuls les métiers de `production.jobSpecialties` produisent dans l'économie virtuelle). À l'étape 9b le projet est seulement enregistré ; il est réalisé à l'étape 9c.
      - **Avant 9c, boucler l'économie** (décidé après 9b : sans eux, personne ne produisait d'outils et la nourriture ne venait que des pêcheurs) :
        - ✅ **A, le fermier (spécialité Agriculture)** : le fermier produit les cultures que la terre du village offre, selon les biomes (plaines : blé, pommes de terre, carottes ; forêt : blé, carottes ; taïga : pommes de terre, betteraves ; savane : blé, betteraves ; réglable). Il lui faut une houe. Les villages déjà analysés doivent être réanalysés (`analyze`) pour trouver leurs cultures.
        - ✅ **B, les artisans transformateurs** : chaque jour, le forgeron, le cuisinier et le boulanger font chacun 8 recettes (multipliées par leur nourriture, leur âge et le niveau de leur bâtiment), à tour de rôle, en consommant réellement les matières du stock virtuel : minerai de fer et bûches → outils en fer (8 de chaque au plus) ; blé → pain, poisson cru → poisson cuit, pomme de terre → pomme de terre cuite (64 au plus). Recettes et plafonds réglables. Ils ne touchent jamais au stock promis aux contrats continus. Les artisans touchent un salaire comme les autres non-producteurs ; la valeur qu'ils ajoutent n'est pas encore comptée dans le PIB.
      - ✅ **9c, chantiers des villages autonomes** : améliorations et chantiers en cours seulement (pas de nouveaux bâtiments avant la phase 4) ; le bâtisseur est approvisionné depuis le stock virtuel. Essayé sur une copie du monde (Pierrelune : amélioration du pêcheur au niveau 2 menée jusqu'au bout) et validé.
        - 9c-1 : commandes de debug `project start` (ordre d'amélioration MineColonies) et `supplybuilder` (remplit les requêtes ouvertes du bâtisseur comme le bouton « donner », et dépose d'avance tout son paquet de matériaux en cours, car il ne les demande qu'un par un).
        - 9c-2 : une vérification par minute (`construction.checkIntervalTicks`), seulement pour les colonies autonomes chargées : lance le chantier du projet, fait fabriquer par l'atelier ce qui manque, approvisionne le bâtisseur, commande le reste par commande directe à un voisin autonome qui l'a (sinon le bâtisseur attend), et donne à manger aux ouvriers affamés (saturation sous `feedBelowSaturation`) : de la nourriture du stock déposée dans leur cabane de travail, choisie selon les règles de MineColonies (niveau de la maison : au niveau 3 et plus, nutrition au moins niveau + 1 ; jamais de cultures brutes ; pas le dernier repas si possible). Cette nourriture compte dans la consommation du jour. La pluie arrête les ouvriers de MineColonies, ce n'est pas un blocage.
      - ✅ **9d, atelier de démarrage** (villages autonomes sans leurs artisans) : fabrique tous les blocs demandés par le bâtisseur (Domum Ornamentum, escaliers, portes, vitres, torches…) en consommant réellement les matières brutes du stock virtuel ; la main-d'œuvre est prélevée sur le trésor et versée dans l'épargne des habitants, comme un salaire (aucun argent détruit) ; il se désactive pour une famille de blocs dès que le village a l'artisan correspondant. Codé : recettes du jeu (établi et tailleur de pierre, la moins coûteuse possible) ; blocs Domum faits avec un bloc de chacune de leurs textures, directement dans la cabane du bâtisseur ; un ingrédient manquant est fabriqué d'abord (un seul niveau, et seulement si toute la recette devient possible) ; main-d'œuvre `workshop.laborPerCraft` = 1 par fabrication ; au plus 64 fabrications par vérification. Simplification validée : l'atelier s'arrête entièrement dès qu'une scierie ou une maçonnerie existe (`workshop.craftsmenBuildings`), pas famille par famille.
10. ✅ **Migrations** :
    - 10a, décision seule : chance de départ chaque jour, plus forte si le bien-être est bas, petite même dans un village stable ; destination choisie selon le bien-être, les relations et la distance ; affiché et noté dans le journal.
      - Codé : chaque jour du calendrier, chaque adulte d'un hameau tire sa chance de départ (de 0,05 % par jour à bien-être 100 jusqu'à 1,5 % à bien-être 0, en ligne droite ; au plus 1 départ par village et par jour). Destination : un hameau connu, sans embargo ni conflit, dont le bien-être dépasse d'au moins 5 points celui du village ; note = bien-être gagné × 2 + relation − distance (5 par centaine de blocs) ; la meilleure note gagne ; aucune destination meilleure = personne ne part. La décision est notée dans les deux villages (10 dernières), écrite dans le journal du serveur et envoyée aux responsables de la colonie. Section de configuration `migration` ; commande `migrations`.
    - 10b, migrations réelles : le villageois quitte sa colonie et arrive comme visiteur à l'auberge du village d'arrivée (l'auberge devient le point d'arrivée des migrants), avec ses compétences et ses traits (génétique simple). Activées par défaut, désactivables en configuration. Repli propre si le village d'arrivée n'a pas d'auberge (pas de crash, pas de migrant perdu : par exemple, la migration vers ce village n'a pas lieu).
      - Codé : le migrant arrive d'abord, puis quitte sa colonie (sans mort, sans tombe) ; s'il ne peut arriver nulle part, rien ne change. Arrivée : visiteur à l'auberge qui a le plus de place (3 visiteurs par niveau, la règle de MineColonies), avec son nom, son genre et ses compétences, et un coût de recrutement réduit (`recruitCostPercent` = 50 % du coût habituel, au moins 1). Repli si l'auberge est absente ou pleine : nouvel habitant à l'hôtel de ville s'il reste un lit libre (il garde son âge) ; sinon il reste chez lui (issue « resté(e) »). Son épargne revient au trésor du village qu'il quitte (argent conservé). Un visiteur recruté reçoit un nouvel âge d'adulte (MineColonies en fait un nouvel habitant). Message aux responsables des deux colonies. Désactivable : `migration.realMigrations` (les décisions sont alors seulement notées). Commande de test `migrate`.
      - Testé sur la copie du monde (une seule colonie, donc avec un réglage temporaire non commité de migration vers soi-même) : auberge pleine et lits pleins -> reste ; lit libre -> nouvel habitant à l'hôtel de ville, même nom et même âge ; place à l'auberge -> visiteur devant l'auberge, épargne rendue au trésor, visiteur conservé après redémarrage. Puis entre deux vraies colonies (Pierrelune et Rochegrise) : vers un village sans place -> reste ; vers l'auberge -> visiteur devant l'auberge ; auberge pleine -> nouvel habitant devant l'hôtel de ville ; compétences recopiées à l'identique dans les deux cas. Gardé tel quel : un visiteur recruté reçoit un nouvel âge d'adulte.
    - Seuil d'activation : départs comme arrivées ne s'activent pour un village qu'une fois qu'il a atteint le rang de hameau (30 habitants, réglable), pour protéger les colonies naissantes.
    - Meilleur accueil : un migrant venant d'un village Terres Liées a bien plus de chances d'être recruté à l'arrivée (coût réduit ou intégration prioritaire s'il y a de la place) que les visiteurs ordinaires de MineColonies.
11. ✅ **Limites de croissance** : rangs selon la population, avec des seuils minimum réglables : hameau à partir de 30 habitants (les migrations s'activent), bourg à partir de 80, ville à partir de 150 ; le plafond d'un rang est le seuil du rang suivant (plafond réglable pour la ville), pour qu'un hameau de 30 habitants puisse accueillir des arrivants. Près du plafond de son rang, le bien-être baisse : cela traduit la saturation des infrastructures du rang. *Le passage d'un rang au suivant (infrastructures nécessaires) est à préciser à l'étape 11.*
    - **Décidé** (paliers ramenés à 30 / 60 / 100 pour ménager le processeur ; tout est réglable) :
      - *Avant-poste* (départ) : 0 à 29 habitants, hôtel de ville niveau 1 ; plafond 30.
      - *Hameau* : dès 30 habitants et hôtel de ville niveau 2 ; plafond 60.
      - *Bourg* : dès 60 habitants, hôtel de ville niveau 3, comptoir niveau 2 et une auberge ; plafond 100.
      - *Ville* : dès 100 habitants, hôtel de ville niveau 4, comptoir niveau 3 et entrepôt niveau 4 ; plafond 150 (ou illimité, réglable).
      - Le **plafond de saturation** dépend seulement des bâtiments construits : un village de 28 habitants qui a déjà son hôtel de ville niveau 2 a un plafond de 60, sans pénalité juste avant d'atteindre 30 habitants.
      - Le **titre du rang** se débloque quand la population et les bâtiments sont réunis, et ne redescend jamais ; affiché dans `info`, avec un message aux responsables de la colonie.
      - **Saturation** : dès 90 % du plafond, la jauge logement baisse, jusqu'à −30 points au plafond (réglable).
      - **Au plafond**, le village refuse les migrants ; les naissances de MineColonies ne sont pas bloquées (seul le bien-être baisse).
      - Codé : section de configuration `growth` (seuils, plafond de la ville, bâtiments de chaque rang sous la forme `bâtiment=niveau`, saturation) ; rang enregistré dans la fiche du village, mis à jour chaque jour et à chaque arrivée de citoyen ; ligne « Rang » dans `info` et commande `growth`. Les rangs se cumulent (un bourg doit aussi avoir les bâtiments du hameau). Le seuil de départ des migrations reste `migration.minPopulation` (30 par défaut, comme le hameau). Les villages de test n'ont pas de plafond.
      - Testé sur la copie du monde : Pierrelune (bâtiments de ville, plafond 150, 18 habitants) reste avant-poste ; avec des seuils abaissés pour le test, elle devient hameau (message et journal), perd 15 points de logement à 18 habitants pour un plafond de 19, et refuse un migrant à son plafond.
12. ✅ **Journaux et messagers** : journal d'événements par village (contrats signés ou rompus, mort d'un gouverneur, migrations, changements de relation), nouvelles retardées selon la distance, consultable dans l'interface de l'hôtel de ville (phase 4, point 15, sous-onglet *Bras droit & Projets*) ; d'ici là, par la commande `journal`.
    - **Repères donnés** : délai des messagers réaliste pour les distances de Tectonic (environ 1 jour par 800 à 1000 blocs, plafonné à quelques jours), journal compact et borné par village (30 à 50 dernières entrées), textes lisibles par le joueur, pour l'afficher tel quel dans le « Journal des messagers » de l'onglet *Bras droit & Projets* (phase 4, point 15).
    - Codé (12a, données et commande) : chaque village garde les 40 dernières entrées de son journal (`journal.entriesKept`), avec le jour de l'événement, le jour où il l'a appris, le type (contrat, relation, gouverneur, rang, migration) et un texte en français. Ses propres événements sont notés tout de suite : contrats continus signés, jours de défaut, ruptures, fins, annulations, commandes directes livrées ou closes (les livraisons normales de chaque jour ne sont pas notées, pour garder le journal court) ; changements d'état des relations, dans les deux villages ; migrations (départ, arrivée, ou « reste ») ; succession du gouverneur ou du bras droit ; nouveau rang. Les événements publics (succession, nouveau rang) partent aussi par **messager** vers chaque village connu : la nouvelle arrive après 1 jour par tranche commencée de 1000 blocs (`journal.messengerBlocksPerDay`), 3 jours au plus (`journal.messengerMaxDelayDays`) ; 1 jour si la distance est inconnue (village de test). Commande `journal`.
    - Testé sur la copie du monde : succession forcée à Rochegrise -> notée chez elle le jour 28, en route vers Pierrelune (environ 780 blocs), arrivée le jour 29 ; embargo puis retour au neutre notés dans les deux journaux ; commande directe annulée notée.
    - **12b, décidé et codé** : pas d'onglet temporaire au comptoir, le journal s'affichera dans l'interface de la phase 4 (point 15) ; quand un messager arrive, les responsables de la colonie reçoivent la nouvelle dans le chat (`journal.notifyNews`, activé par défaut).
13. ✅ **Contrôle de fin de phase** : vérifier les critères ci-dessous.
    - Test automatique (`PhaseThreeGameTests`) : deux villages autonomes laissés seuls 6 jours, dans l'ordre de la journée réelle (messagers, relations, contrats, gouverneurs) : ils signent seuls un contrat, le pain est livré et payé, la relation monte, la signature est dans les deux journaux. 121 tests au vert, `./gradlew build` réussi.
    - Sur la copie du monde (Pierrelune autonome, Rochegrise colonie du joueur) : le gouverneur de Pierrelune propose une commande au bras droit de Rochegrise ; acceptée, elle est livrée et la relation passe de 0 à +1 ; la commande livrée est dans les deux journaux ; une succession à Pierrelune arrive à Rochegrise par messager le lendemain. Un gouverneur prudent refuse de traiter quand la relation est négative (−13 après une rupture). Migrations entre les deux colonies : déjà vérifiées à l'étape 10 (auberge, hôtel de ville, « reste »).
    - Point d'équilibrage relevé : un échange rapportait +1 par jour et le retour vers neutre retirait 1 par jour, donc un contrat continu faisait à peine monter la relation. **Décidé** : retour vers neutre d'1 point tous les 3 jours (`relations.decayIntervalDays`), gain d'échange inchangé (+1 par jour, +5 en fin de contrat) : progression naturelle pendant les contrats, amitiés et rancunes durables. Noms des objets du journal : laissés tels quels (langue du serveur) ; clés de traduction Minecraft avec l'interface de la phase 4.

**Règles transversales de la phase 3** (décidées, à appliquer dans les étapes indiquées)

- **Stock virtuel, jamais dans les coffres** : le stock d'un village autonome reste 100 % virtuel. Il n'est jamais matérialisé dans les coffres de son entrepôt (pillage, synchronisation inutile). De vrais objets ne sont déposés dans MineColonies que lorsqu'un PNJ en a besoin pour ne pas être bloqué, en priorité les matériaux du bâtisseur pour un chantier en cours (étape 9c). La richesse d'un village se verra plus tard par ses stands au comptoir.
- **Commandes d'inspection réservées aux administrateurs** : toutes les commandes `/terresliees` (stocks, besoins, trésor…) demandent le niveau opérateur (debug). Un joueur consulte ses ressources dans son entrepôt MineColonies, puis par le bras droit et l'interface ; il ne peut pas lire les chiffres internes des villages IA.
- **Gouverneur (IA) et bras droit (joueur)** (étapes 7 à 9) :
  - Les villages autonomes sont dirigés par un **gouverneur**, qui décide seul : contrats, diplomatie, constructions.
  - La colonie du joueur est dirigée par le joueur. Sa fiche de personnage représente son **bras droit** (conseiller, intendant). Il a les mêmes données de base qu'un gouverneur (nom, âge, traits, vieillissement, succession à ± 15), mais **ne prend jamais de décision commerciale ou diplomatique sans l'accord du joueur**, sauf si le joueur active une option de délégation.
  - À partir des étapes 8 et 9, le bras droit filtre les offres et fait des recommandations selon ses traits. Par exemple, face à un risque de pénurie de blé, un profil *prudent* ou de priorité *bien-être* conseille de développer l'agriculture locale, tandis qu'un profil *opportuniste* ou de priorité *richesse* propose un contrat d'importation.
  - Colonie du joueur ou village autonome : drapeau `autonomous` de la fiche du village (décidé à l'étape 8).
- **Production hybride pour la colonie du joueur** (étape à choisir au moment de la coder) :
  - Quand les chunks de la colonie sont chargés (joueur présent), la production repose uniquement sur le vrai travail des citoyens MineColonies, sans double comptage avec la simulation.
  - Quand ils sont déchargés (joueur absent, en expédition ou hors ligne), la simulation quotidienne prend le relais, avec un rendement réduit réglable (**60 %** par défaut) et plafonné par la place libre dans l'entrepôt.
  - Cela modifiera la production de la phase 2 (aujourd'hui toujours simulée) pour la colonie du joueur.
- **Migrations et autonomie** : migrations à partir du rang de hameau (30 habitants, réglable), alignées avec les rangs de l'étape 11 ; accueil prioritaire des migrants Terres Liées, avec repli propre sans auberge (étape 10) ; chantiers autonomes pour les villages IA (étape 9).

Fréquence : toutes les décisions de cette phase (gouverneurs, relations, migrations) sont calculées une fois par jour de jeu, comme l'économie.

**Critères de fin** : deux villages commercent entre eux par contrat, leurs relations évoluent, des villageois migrent de l'un à l'autre.

### Phase 4 – Transport, visuels, logistique et urbanisme

**Objectif** : les marchandises voyagent réellement, et les villages prennent une forme physique cohérente.

0. **Villages de départ déjà développés** (en tête de phase, pour casser le problème de l'œuf et de la poule : sans eux, tous les villages partent de zéro et s'attendent pour commercer) : 2 ou 3 villages générés au démarrage, au profil équilibré (autosuffisants en nourriture et logements, avec un surplus régulier de matériaux essentiels : bois, planches, pierre, quelques vivres et minerais de base) et à l'échelle modérée pour ne pas écraser la progression du joueur (par exemple 1 bourg vers 30 habitants, proche du seuil migratoire, et 1 ou 2 plus petits de 15 à 25 habitants ; comptoir niveau 1 à 3). Option de configuration pour désactiver la génération (carte vierge). Ces villages sont hors du quota de colonies du joueur : la colonie est créée puis aussitôt abandonnée (une colonie abandonnée continue de vivre, comme Pierrelune sur la copie de test).
   - **0a, villages virtuels dès le jour 1** : choix des sites sans charger de chunks, avec la hauteur du sol donnée par le générateur de terrain (compatible Tectonic) pour mesurer la pente et chercher un terrain plat et habitable ; distance d'au moins 800 blocs, cible 1 000 à 1 200 (point 8). Le village a tout de suite une population, des productions et des stocks en chiffres, et il commerce.
     - **Décisions** :
       - Population fixe tant que le village est virtuel, pour correspondre aux plans Structurize de la 0b. Trésor, stocks, relations et journal évoluent normalement.
       - La génération se déclenche quand le joueur fonde sa première colonie ou revendique une colonie abandonnée. Les sites sont placés autour de cette première colonie. La règle anti-empiètement vaut aussi contre les colonies abandonnées déjà présentes.
       - **Couronne proche** : 3 villages entre 800 et 1 200 blocs de la 1re colonie (1 bourg d'environ 30 habitants avec comptoir niveau 2, et 2 villages de 15 à 25 habitants avec comptoir niveau 1). Ils sont connus du joueur dès le départ.
       - **Couronne lointaine** (exploration) : 4 à 6 villages entre 3 500 et 6 000 blocs (toujours au moins le rayon des voisins connus + 500 blocs), espacés d'au moins 800 blocs. Ils sont hors du rayon des voisins connus du joueur (brouillard de guerre). Ils se connaissent entre eux et sont actifs dès le départ : stocks et trésor de départ prêts, commerce et diplomatie entre eux. Leurs profils sont un peu plus développés : 1 ou 2 bourgs de 35 à 50 habitants (comptoir niveau 2 à 3) et des villages de 26 à 35 habitants (comptoir niveau 1 à 2).
       - Nombre, distances et profils des deux couronnes dans une nouvelle section de configuration ; chaque couronne est désactivable.
       - **Biomes** : exclus, les océans, rivières, plages, sommets et terrains trop en pente, ainsi que les biomes où rien ne pousse. **Gardés**, les déserts, savanes et badlands plats, pour un commerce spécialisé.
       - **Village désertique** : agriculture d'oasis (blé, pastèques, canne à sucre, cactus, cultures sèches de MineColonies) qui le nourrit et lui laisse un surplus ; points forts : sable, grès, pierre et minerais (verre plus tard) ; faiblesse : pas de bois, qu'il achète aux villages de plaine et de forêt. Plus tard, avec les saisons : pas d'hiver au désert, donc vente de nourriture hors saison aux villages enneigés.
       - **Variété** : un biome déjà présent dans la couronne est défavorisé ; au moins 2 des 3 villages proches ont du bois, si le terrain le permet.
       - Rayon des voisins connus : 3 000 blocs par défaut.
       - **Village côtier** (plus tard, pour les ports du point 6) : drapeau posé quand une plage ou un océan se trouve à environ 150 à 250 blocs du centre. Le centre lui-même reste interdit sur une plage.
       - Tectonic ajouté en `localRuntime` (test local seulement, non publié) ; les tests doivent aussi passer sans lui.
       - Calcul journalier étalé sur plusieurs ticks : plus tard (7 à 9 villages seulement).
     - ✅ **0a-1** (essayé sur une copie du monde et validé : deux bourgs, production, paie, contrôle du PIB et commerce avec Pierrelune) : type de village virtuel (numéros à partir de -1000), ouvriers fictifs passant par les mêmes règles que les vrais (production, artisans, paie, consommation, bien-être simplifié), 4 profils réglables (bourg, village, grandbourg, grandvillage), ressources de base plus celles des biomes du site lus sans charger de chunks, 5 jours de production en stock au départ, commande `virtual create`. Ajouts aux valeurs par défaut : la pierre (`c:cobblestones`) compte pour la spécialité construction, et la scierie fait des planches.
     - ✅ **0a-2** (validé en jeu sur un monde neuf : départ automatique, 7 villages, pas de doublon au rechargement) : les deux couronnes sont générées une fois par monde, autour de la première colonie de joueur. La recherche tourne dans un fil séparé, car mesurer une hauteur est lent avec Tectonic (environ 20 s au total, sans ralentir le serveur) ; aucun chunk n'est chargé. Deux climats réglables : aride (déserts, badlands) et froid (biomes enneigés). Si la couronne proche manque de place, la recherche va jusqu'à 2 000 blocs. Essais : `world-test`, puis 3 mondes neufs avec Tectonic (3 villages proches et 5 ou 6 lointains à chaque fois).
     - Tectonic se demande avec `-PavecTectonic` (exemple : `./gradlew runServer -PavecTectonic`), pour ne pas changer le relief des mondes existants.
     - ✅ **0a-3** (essayé sur une copie de monde et validé) :
       - une colonie fondée plus tard découvre ses 3 plus proches voisins dans le rayon des voisins connus, colonies et villages virtuels confondus ;
       - les gouverneurs des villages virtuels font des offres au bras droit du joueur ; tant qu'une offre attend sa réponse, ils traitent avec les autres villages ;
       - le vendeur d'un contrat continu n'a plus besoin d'une place de marchand (seul l'acheteur en occupe une, comme prévu à l'étape 7 de la phase 3) ;
       - deux climats de plus, taïga et forêt : spécialité bois, et un bûcheron à la place du pêcheur. Profil grandvillage : 26 à 35 habitants. Seuls les nouveaux villages en profitent.
   - **0b, matérialisation à l'approche d'un joueur** : les plans sont collés d'un coup avec Structurize (fermes, bûcheron ou carrière, comptoir…, cohérents avec ce que le village vend), les bâtiments enregistrés dans MineColonies et les habitants apparaissent. Aucun chunk n'est forcé à rester chargé : loin du joueur, la simulation quotidienne prend le relais.
   - **Spécialisation des villages virtuels** (✅ étape A) : chaque village produit beaucoup dans son domaine et trop peu ailleurs, pour que les villages aient besoin les uns des autres.
     - Bois : vend bûches et planches ; couvre environ 75 % de sa nourriture, achète pierre et charbon. Agriculture : vend de la nourriture ; couvre environ 65 % de ses bûches, achète planches, pierre et charbon. Minerais : vend pierre et charbon ; couvre environ 65 % de sa nourriture et de ses bûches, achète ses planches. Désert : inchangé.
     - Besoins propres aux villages virtuels, légers et sans effet sur le bien-être : pierre, planches et charbon. La colonie du joueur n'est pas concernée.
     - Couronne proche : au moins un village agricole si le terrain le permet ; volontairement sans forgeron (au joueur de vendre des outils). Pierre et charbon peuvent aussi y manquer. Couronne lointaine : chaque village connaît un vendeur de ce qui lui manque, s'il existe ; la colonie du joueur n'en découvre aucun.
     - Gouverneurs : ils achètent d'abord ce dont il manque la plus grande part, et non la plus grande quantité. Priorité bien-être : la nourriture passe en premier dès qu'il en manque 25 %. Priorité richesse : ils achètent avant de vendre quand quelque chose manque.
     - Essai de 60 jours sur 8 villages : 456 accords contre 43 avant ; sur 200 jours, nourriture à 100 % et aucun trésor vidé.
   - **Saisons, étape B, avant la 0b** (✅) :
     - Sans Serene Seasons, rien ne change. La saison est seulement lue ; elle est séparée du calendrier des âges.
     - Seuls les paysans la subissent, dans les villages virtuels et dans la production simulée de la colonie du joueur.
     - Les gouverneurs font une réserve de nourriture en été et en automne, pour 24 jours d'hiver ; en climat chaud, aucune.
     - Dans un monde à saisons, les nouveaux villages gardent plus de paysans (part de nourriture tenue en moyenne sur l'année, plus 15 % de marge). Des villages créés avant l'ajout de Serene Seasons n'ont pas cette adaptation et peuvent manquer de nourriture en fin d'hiver.
     - Facteurs par saison (tempéré 100/120/75/30 %, froid 90/110/60/10 %, chaud 100 %) et jours de réserve d'hiver dans la configuration ; Serene Seasons et GlitchCore en `compileOnly`/`localRuntime` derrière `-PavecSaisons`, dépendance `optional`. Compatibilité optionnelle avec Serene Seasons, pour moduler la production agricole des villages virtuels et hors chunks selon la saison et le climat du biome (pas d'hiver au désert). D'ici là, garder la production par biome facile à moduler. Voir aussi la production agricole saisonnière, dans la phase du climat.
   - **Diversité alimentaire, étape C, avant la 0b** (✅) :
     - Trois familles réglables : céréales, légumes et fruits, viande et poisson. La barre de faim du joueur et les habitants des colonies chargées ne sont pas concernés.
     - Un repas garde la même quantité totale, mais chaque famille en stock en fournit au moins 15 %. Une famille compte si elle a été mangée dans les 7 derniers jours.
     - Jauge nourriture des villages autonomes plafonnée à 78, 90 ou 100 avec 1, 2 ou 3 familles. Ce n'est pas une famine : la production ne baisse pas.
     - Les gouverneurs achètent un petit lot de la famille qui va manquer, après les vrais besoins (avant pierre, planches et charbon pour la priorité bien-être et à partir de 30 habitants), et seulement avec la part du trésor au-dessus de 60 par habitant. Un village garde 5 jours de chaque famille avant de vendre.
     - Éleveur (`cowboy`) : 4 blés donnent 2 bœufs, seulement si le village a toute la nourriture qu'il vise, réserve d'hiver comprise. Dans les nouveaux villages agricoles, 15 % des paysans deviennent éleveurs. Chaque village lointain connaît un vendeur des familles qui lui manquent, s'il en existe un.
     - Essais de 192 jours avec et sans saisons : nourriture à 100 %, aucun trésor vidé.
   - **Règle anti-empiètement** : avant de valider un site candidat, vérifier la distance minimale (cercle d'exclusion d'au moins 800 blocs, ou 2 × le rayon maximal d'une colonie MineColonies + 150 à 200 blocs de marge si la taille maximale est agrandie) contre **tous** les villages et colonies existants, colonie du joueur comprise, et pas seulement contre le dernier village placé ; nombre de tentatives limité pour ne jamais bloquer sur un océan ou un grand massif.
   - **Performances** : au-delà de 40 à 50 villages, étaler le calcul journalier sur plusieurs ticks.

1. Caravanes avec AstikorCarts Redux, marchand + 1 ou 2 gardes selon la valeur.
2. Routes calculées une fois par A*, gardées en mémoire.
3. Simulation hors chunks chargés : position calculée selon le temps écoulé, équipage et cargaison sauvegardés, réapparition quand le joueur approche. Ne pas forcer le chargement des chunks.
4. Routes vivantes : compteur de passages par bloc, herbe → chemin de terre → gravier → pavés ; une route abandonnée se recouvre d'herbe.
5. Attaques de caravanes : blessure ou capture, rançon (payer, sauvetage, abandon).
6. Ports et bateaux : modèle 3D sans interaction en mer, interaction au port seulement, route maritime A* par l'eau.
7. Naufrages : risque selon tempête, distance et niveau de navigation du capitaine ; épave réelle avec coffres et noyés ; quête de récupération.
8. Distance entre villages : au moins 800 blocs, cible 1 000 à 1 200 blocs (adaptée à Tectonic), configurable. Voisins connus au départ : rayon de 2 500 à 3 500 blocs, réglable, pour qu'aucun village ne démarre isolé derrière une montagne ou une mer.
9. **Comptoir de commerce dynamique** :
   - Sans marchand, le comptoir est une grande place centrale vide avec des emplacements marqués : 1 au niveau 1, jusqu'à 8 au niveau 5.
   - Dès qu'un marchand local ou une caravane s'installe, un petit stand de vente apparaît sur un emplacement libre, avec un auvent et des décors adaptés à la ressource vendue ou au village partenaire, puis disparaît à son départ.
   - Apparition et disparition par événements, sans aucun calcul à chaque tick.
   - **Interface du comptoir** : le comptoir gère exclusivement les contrats sur le long terme (contrats continus et échanges mutuels, qui occupent une place de marchand). Les commandes directes (*one-shot*) n'y apparaissent pas : elles passent par le bras droit (ou le sous-onglet *Commerce & Contrats* de l'interface « Terres Liées », point 15).
   - **Stands thématiques** : l'apparence du stand suit le contrat actif : boucherie pour la viande, maraîcher pour les légumes et le blé, matériaux pour le bois et la pierre, ou drapeau et couleurs du village partenaire pour un contrat de plusieurs ressources.
   - **Achats directs au stand et transport visuel** : quand un restaurant ou un artisan (par exemple le boulanger) manque d'un ingrédient que la colonie ne produit pas, ou qui est hors saison, et qu'un contrat actif le fournit, il peut l'acheter directement au stand (la quantité est prise sur le quota du contrat). Il rentre à sa cabane en portant à deux mains un modèle 3D (modèles Blockbench génériques : sac de grain, caisse de maraîcher, paquet de viande, fagot), avec une sécurité anti-blocage.
   - **Nomenclature des modèles Blockbench** (en cours de réalisation ; Java Block/Item 16×16, sauf mention contraire) :
     - *4 colis portés à deux mains, réutilisés sur les stands* : `grain_sack`, `produce_crate`, `meat_bundle`, `material_bundle`.
     - *Décors 1×1 des stands thématiques* : `butcher_block`, `market_scale`, `crate_stack`.
     - *Bras droit* : galerie de 4 à 6 textures de villageois 2D (`.png` 64×64).
     - *Plus tard, gros contrats (comptoir niveau 4-5)* : `caravan_cart` (Modded Entity).
   - **Caravanes physiques hybrides** : le trajet est chronométré hors champ (aucun calcul lourd, zéro lag). Dès que les chunks sont chargés, la caravane apparaît physiquement en bordure de colonie et va jusqu'au comptoir : marchand aux couleurs de son village, 1 ou 2 mules bâtées, ou un chariot modélisé pour les gros contrats (comptoir niveau 4-5), et une escorte éventuelle (voir points 1 et 3).
10. **Découplage logistique** : le comptoir (niveaux 1 à 5) reste la place commerciale centrale, pour le marché local et les caravanes terrestres. Le port maritime (bateaux) et la gare ferroviaire (trains) sont des bâtiments logistiques séparés qui alimentent le comptoir, selon la géographie du village (un village côtier aura un port, un village relié au réseau ferré une gare).
11. **Urbanisme par quartiers des villages autonomes (IA)** : zonage fonctionnel décidé à la fondation, selon le relief et les biomes proches.
    1. *Centre urbain* : hôtel de ville, comptoir, entrepôt, auberge ou taverne, gardes et artisans urbains.
    2. *Quartier agricole* (zones plates) : fermes, champs et élevages.
    3. *Quartier forestier et scierie* (lisière de forêt) : bûcherons, scierie et menuiserie.
    4. *Quartier minier et forge* (collines, reliefs) : mine, fonderie, forgeron et tailleur de pierre.
    5. *Pôle logistique* : port et gare, reliés directement au comptoir.
    - Règle du **binôme travail-logement** : construire les habitations près des ateliers et fermes du même quartier, et y loger les travailleurs correspondants.
    - **Respect du relief** : un score de placement écarte les pentes trop raides, pour éviter les terrassements irréalistes.
12. **Infrastructures adaptatives**, calculées sur la carte des hauteurs (heightmap) sans charger les chunks :
    - *Voies ferrées* : tracé par A* pondéré (coût faible sur le plat, élevé pour un pont au-dessus d'une rivière ou d'une crevasse, très élevé pour un tunnel sous une montagne), pour contourner naturellement l'obstacle, ou le franchir ou le percer quand le détour est trop long.
    - *Routes maritimes* : ligne droite en mer ouverte, contournement des îles et des côtes, avec vérification d'une largeur et d'une profondeur minimales navigables.
13. **Gouverneur ou bras droit physique** : il apparaît près de l'hôtel de ville seulement quand un joueur est dans la zone, avec un menu de discussion et de négociation au clic droit.
    - **Bras droit physique (au début de la phase 4)** : une entité PNJ propre à Terres Liées, indépendante des citoyens MineColonies (pas de lit, de métier ni de mort à gérer, aucun conflit avec MineColonies), présente près de l'hôtel de ville quand le joueur est dans la zone. Un clic droit affiche directement ses conseils, les propositions en attente et les commandes directes.
    - **Recrutement du bras droit** : à la fondation de la colonie du joueur, un bras droit est attribué d'office, au hasard. Si le joueur le renvoie, ou à sa mort ou sa retraite, l'interface propose **3 candidats** aux profils contrastés, parmi lesquels le joueur choisit.
    - **Origine et rituel** : à la fondation de la colonie, et pour chaque remplaçant choisi parmi les 3 candidats, le bras droit sort du sol sous forme de squelette, avec ses traits tirés au hasard.
    - **Déguisement** : juste après sa sortie du sol, une fenêtre permet au joueur de lui choisir un skin de villageois dans une galerie prédéfinie, pour qu'il se fonde dans la colonie.
    - **Invulnérabilité et cycle** : il ne subit aucun dégât et les monstres l'ignorent. À 70 ans, ou s'il est renvoyé, il retourne sous terre et le choix parmi 3 candidats commence.
    - **Routine** : en journée, 80 % du temps à se promener dans le village et 20 % à l'hôtel de ville ; la nuit, il reste à l'hôtel de ville. Pour transmettre un ordre de construction, il va physiquement jusqu'au bâtisseur (avec une sécurité si le chemin est bloqué).
    - **Appel au clavier** : une touche dédiée le fait rentrer dans le sol là où il se trouve, puis ressortir du sol juste devant le joueur.
    - **Répliques** : il prononce une phrase propre à chaque moment (sortie du sol, retraite à 70 ans, renvoi anticipé), avec des variantes selon son trait dominant : neutre, ambition, prudence, générosité ou agressivité.
14. **Exploration** : découverte des villages plus lointains grâce aux explorateurs ou aux cartographes. *Les explorateurs et cartographes sont aussi listés en phase 5 (points 1 et 2) : à regrouper au moment de planifier la phase 4.*
15. **Interface « Terres Liées » de l'hôtel de ville** (avancée de « Plus tard » à la phase 4) :
    - On garde la structure et le style parchemin de l'interface MineColonies, avec ses onglets d'origine intacts. Un onglet dédié « Terres Liées » ouvre 5 sous-onglets : *Vue d'ensemble*, *Économie & Stocks*, *Commerce & Contrats*, *Diplomatie & Réseau*, *Bras droit & Projets* (la diplomatie a son propre sous-onglet pour ne pas être noyée dans le commerce).
    - 3 courbes d'évolution tracées à l'encre sur papier quadrillé : trésor du village, productivité globale, population. Sélecteur de période : 10 jours, 30 jours ou 1 an. Elles reposent sur un historique glissant enregistré une fois par jour dans la fiche du village.
    - Les règles de contenu de la section « Plus tard » restent valables (traits décrits par des mots, données internes cachées au joueur).
    - Tous les sous-onglets gardent le style parchemin MineColonies, sans scores bruts internes ni villages non découverts.
    - **Commerce & Contrats** :
      - *Colonne gauche (Réseau & Comptoir)* : bandeau des emplacements occupés et libres selon le niveau du comptoir (1 à 8), avec l'icône du type de stand actif (viande, maraîcher, matériaux ou drapeau du partenaire) ; liste des villages connus seulement (nom, couleurs ou bannière, distance, statut diplomatique lisible : Allié, Neutre, Tendu / Dégradé, Embargo, En conflit) ; bouton « Nouveau contrat » (choix manuel du partenaire, de la ressource, du quota par jour et de la durée).
      - *Colonne droite (Flux actifs & Propositions)* : cartes des contrats en cours (partenaire, ressource, quota par jour, prix unitaire, durée restante, état physique : *Stand installé*, *Caravane en route*, *En attente de stock*) ; offres reçues, avec la phrase d'avis du bras droit selon sa personnalité et les boutons Accepter / Refuser ; alertes visuelles en cas de retard, de risque de rupture ou d'échéance proche.
    - **Diplomatie & Réseau** :
      - *Colonne gauche (Carte des relations, réseau connu)* : toile diplomatique en style parchemin reliant les bannières des villages connus, y compris les relations **entre les autres villages**, apprises peu à peu par les messagers, les rumeurs des caravanes et plus tard les explorateurs (brouillard de guerre respecté). Seulement des statuts lisibles (*Allié*, *Neutre*, *Tendu*, *Embargo / Conflit*), jamais les scores numériques bruts dans l'interface finale.
      - *Colonne droite (Actions diplomatiques & rumeurs)* : fiches des villages connus (dirigeant, personnalité perçue, pactes actifs) ; actions diplomatiques envoyées par messager : envoyer un émissaire ou un présent pour réchauffer une relation, proposer un pacte commercial ou une alliance, décréter un embargo, proposer une médiation entre deux partenaires tendus ; **effet domino** sur les alliés et les rivaux, avec les réactions du bras droit selon ses traits ; encart compact *Rumeurs & émissaires en route*.
    - **Bras droit & Projets** :
      - *Colonne gauche (Fiche du bras droit)* : portrait avec le skin de villageois choisi (jamais le squelette), nom, âge (rapporté aux ~70 ans de la retraite), étiquettes de personnalité lisibles ; boutons rapides **Appeler**, **Changer de skin** et **Renvoyer** (retour sous terre puis choix parmi 3 candidats) ; case de délégation « Laisser gérer les offres courantes », décochée par défaut.
      - *Colonne droite (Projets, Conseil & Dépêches)* : 1 à 3 recommandations du jour filtrées par ses traits (avec un bouton d'action rapide quand c'est possible) ; suivi de l'ordre de construction actif (avancement, bâtisseur assigné, bouton pour envoyer le bras droit transmettre l'ordre) ; journal compact des messagers (délai selon la distance) ; bouton **Conseil de guerre** grisé et verrouillé (*Disponible avec les explorateurs et la caserne*, voir phase 5 point 14).
    - Cohérence visuelle : réharmoniser la maquette de la *Vue d'ensemble* sur le même gabarit parchemin MineColonies au moment d'attaquer la phase 4.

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
14. **Conseil de guerre** (guerre et exploration) : si le joueur montre des ambitions militaires, le bras droit propose un plan de préparation étape par étape (ordre de construction des casernes et des forges, murailles, stocks). Une fois les explorateurs en jeu, il exploite leurs renseignements et peut convoquer les chefs des armées à l'hôtel de ville (conseil de guerre) pour proposer une stratégie au joueur.

### Phase 6 – Spécialisations et identité

1. Mines : 1 mineur de plus par niveau (3-4 max), rôles (creuser, étayer, transporter), effondrements, trois-huit au niveau maximum.
2. Villages d'enchanteurs et forgerons légendaires.
3. Farmer's Delight : vraies cultures et vrais plats.
   - **Diversité alimentaire** (à intégrer dans le calcul des besoins et du bien-être, puis à approfondir ici avec Farmer's Delight) : les besoins alimentaires sont répartis par grandes familles (féculents et céréales, protéines viande ou poisson, fruits et légumes, plats cuisinés). Un régime monotone (100 % pain ou 100 % poisson) rassasie les habitants (pas de pénurie mortelle), mais plafonne ou réduit la note de bien-être alimentaire, ce qui pousse les gouverneurs à importer les familles manquantes et stimule les échanges entre biomes. Si un mod comme Diet est installé, s'appuyer sur ses tags ; sinon, utiliser les tags classiques `#c:foods/...`.
4. Mobilier utilisé par les villageois.
5. Origines des villages (Japon féodal, médiéval européen, etc.) liées au biome.
6. Climat par biome (Serene Seasons, Cold Sweat), catastrophes rares, épidémies rares.
   - **Production agricole saisonnière** (points 3 et 6) : la production des cultures, physique comme simulée en arrière-plan, varie selon la saison active de Serene Seasons et le climat du biome (plantes d'été, plantes d'hiver, cultures toute l'année). Hors saison, la production d'une culture chute ou s'arrête, ce qui pousse les villages à constituer des réserves ou à commercer avec des villages d'autres biomes.
7. Intendant (bras droit) qui place les bâtiments selon des objectifs, avec veto du joueur.

### Phase 7 – Âge industriel et créatures

1. Arbre technologique : artisanat puis âge industriel avec Create (plans tout faits).
2. Trains de voyageurs et de marchandises, jauge d'attrait touristique.
3. Dragons d'Ice and Fire, œufs de dissuasion, maîtres dragons (joueurs uniquement).
4. Village des Myrmex (origine rare, tactiques souterraines).
5. Dialogues des villageois : répliques à trous + mémoire, puis module IA et voix externe (**optionnel, en fin de feuille de route, après le bras droit physique**) :
   - **Architecture externe, sans lag** : aucun modèle d'IA en Java. Le mod échange en HTTP / JSON asynchrone avec une passerelle Python sur un second PC local (Ollama, llama.cpp ou API compatible). Réglages : URL ou IP, modèle, marche/arrêt. Si le serveur externe est éteint, retour silencieux aux répliques scriptées.
   - **Proximité (KV-cache)** : à l'approche d'un village, envoi en arrière-plan du contexte commun (nom, rang, saison, bien-être, pénuries et surplus, contrats, journal, gouverneur) ; à l'interaction, ajout de la fiche vivante du PNJ.
   - **Mémoire à la demande** : mémoire persistante, dans un dossier par village, seulement pour les personnages clés (bras droit, gouverneurs, marchands) et les habitants déjà rencontrés.
   - **Voix** : appuyer pour parler (touche dédiée) ou saisie rapide sans micro ; reconnaissance vocale rapide (Faster-Whisper), réponse courte du modèle en streaming (1 à 3 phrases), synthèse (Piper ou Kokoro) jouée en audio 3D OpenAL à la position du PNJ. Profils vocaux selon le genre, la tranche d'âge et le rôle.
   - **Bulle optionnelle** (réglage client) : bulle style parchemin au-dessus du PNJ, avec trois modes : *Voix seule*, *Voix + bulle*, *Bulle seule*. **Jamais dans le chat.** Coupure propre si le joueur s'éloigne.

### Plus tard (phase à définir)

Décidé, mais pas encore placé dans une phase : ne pas coder avant d'avoir choisi la phase.

**Stocks et coffres**

- Loin du joueur, les stocks restent des chiffres dans la fiche du village.
- Quand le joueur s'approche et que le village se charge, une partie des stocks est versée dans les vrais coffres de l'entrepôt. Le comptoir puise dans les chiffres pour rester cohérent.
- Usure des outils, pour que la demande d'outils ne s'arrête jamais.

**Changement de spécialité**

- Raisons : épuisement de la ressource, marché saturé chez les voisins, choix du gouverneur, découverte d'un gisement ou nouvel âge technologique.
- Délai minimum d'environ une saison de jeu entre deux changements, et un coût de reconversion.

**Régimes politiques** (pour une phase après la phase 3)

- Chaque village aura un régime : empire ou royauté, république, régime marchand (capitaliste), régime collectiviste (communiste).
- Le régime changera le mode de succession du gouverneur (héritier, élection, désignation…) et certains paramètres économiques : fiscalité, redistribution, ouverture commerciale.

**Interface joueur « Terres Liées » dans l'hôtel de ville** (avancée en phase 4, point 15 : structure en 5 sous-onglets et courbes décidées là-bas ; le contenu ci-dessous reste la référence, et s'enrichira avec les phases suivantes)

- Elle sera complétée à chaque phase qui apporte des données au village (caravanes, ports et gares, régimes politiques, etc.).
- Un bouton « Terres Liées » dans l'interface de l'hôtel de ville MineColonies ouvre une fenêtre à 4 onglets :
  - **Économie** : trésor, bilan des recettes et dépenses de la veille, PIB du jour, surplus disponibles et pénuries principales.
  - **Gouvernance et population** : fiche du gouverneur (nom, âge, personnalité, priorité, traits décrits par des mots et non par des chiffres), rang du village, répartition enfants / adultes / anciens, score de bien-être avec ses 5 jauges (nourriture, logement, sécurité, emploi, salaires).
  - **Diplomatie et contrats** : villages connus, état des relations, réputation du joueur, contrats en cours et état des migrations.
  - **Journal** : chronique des événements apportés par les messagers.
- Données cachées au joueur (moteur interne et commandes d'administration seulement) : contrôle d'équilibre du PIB, probabilités brutes (décès, héritage des traits, scores de décision des gouverneurs), compteurs internes en jours de simulation, informations sur les villages pas encore découverts.

**Divertissements**

- Tavernes, fêtes et loisirs s'ajouteront aux besoins concrets dans le calcul du bien-être (étape 5 de la phase 3).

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

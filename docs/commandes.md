# Commandes de debug – Terres Liées

Toutes les commandes commencent par `/terresliees` et sont réservées aux **opérateurs** (niveau 2, comme `/give`). En solo, il suffit que les commandes soient activées dans le monde.

La touche **Tab** propose les sous-commandes, les noms d'objets et les spécialités.

## Désigner un village

Les commandes `village` s'appliquent à un village, désigné de deux façons :

| Forme | Village visé |
| --- | --- |
| `here` | la colonie MineColonies dans laquelle vous vous trouvez |
| un numéro positif (`1`, `2`…) | la colonie MineColonies de ce numéro, dans la dimension où vous êtes |
| un numéro de `-1` à `-999` | un village de test (voir plus bas), dans la dimension où vous êtes |
| un numéro de `-1000` ou moins | un village virtuel (voir plus bas), dans la dimension où vous êtes |

Utiliser une commande sur une colonie qui n'a pas encore de village économique le crée : nom tiré au hasard, trésor de départ, analyse du terrain.

## Consulter un village

| Commande | Description |
| --- | --- |
| `/terresliees village <village> info` | Fiche complète : nom, date du calendrier du mod (année et jour), saison, climat, production agricole en % et réserve d'hiver visée, variété des repas (familles mangées ou absentes sur 7 jours, plafond de la jauge nourriture), gouverneur (nom, âge, personnalité, priorité), population par tranche d'âge, nombre de villages connus, votre réputation auprès du village, bien-être du dernier jour (score sur 100 et ses 5 jauges), trésor, PIB et impôts du dernier jour, contrôle du PIB (PIB par la production / PIB par les revenus, avec le revenu des producteurs et la marge du trésor, puis « OK » ou « ÉCART de … »), salaires du dernier jour (dont achats de production), dépenses des villageois, épargne totale, spécialité et niveau, comptoir de commerce (niveau et nombre de marchands, mis à jour après chaque construction ou amélioration et à chaque passage du jour), crédit total des joueurs au comptoir et budget que le village peut encore dépenser aujourd'hui pour acheter aux joueurs, échanges débloqués, stocks, productions, ressources naturelles (15 premières). |
| `/terresliees village <village> workers` | Ouvriers producteurs : métier, spécialité, coefficient d'outil (ou « SANS OUTIL »), nourriture en %, « ancien 70% » pour un ancien, « saison 30% » pour un paysan en hiver (avec Serene Seasons), production par jour. *Colonie réelle uniquement.* |
| `/terresliees village <village> prices` | Marché du village : pour chaque ressource en stock, produite ou demandée, le stock et le stock de référence, la demande moyenne par jour, le multiplicateur de prix (de x0,50 à x1,50) et les prix intérieur et d'export du village. |
| `/terresliees village <village> citizens` | Tous les habitants : numéro entre crochets, âge et tranche d'âge (enfant, adulte, ancien), métier (ou « sans emploi », « enfant »), paie du jour (« payé à la production » pour les producteurs, sinon « salaire »), logé ou non, épargne. *Colonie réelle uniquement.* |

## Modifier un village

| Commande | Description |
| --- | --- |
| `/terresliees village <village> rename <nom>` | Change le nom du village (les espaces sont acceptés). |
| `/terresliees village <village> treasury add <montant>` | Ajoute de l'argent au trésor. |
| `/terresliees village <village> treasury remove <montant>` | Retire de l'argent du trésor. Refusé s'il n'y en a pas assez. |
| `/terresliees village <village> stock add <objet> <quantité>` | Ajoute une ressource aux stocks (ex. `minecraft:oak_log 64`). |
| `/terresliees village <village> stock remove <objet> <quantité>` | Retire une ressource des stocks. Refusé s'il n'y en a pas assez. |
| `/terresliees village <village> level <1-3>` | Force le niveau de spécialité. Il remonte tout seul si la colonie est assez grande. |
| `/terresliees village <village> specialty <spécialité>` | Force la spécialité : `NONE`, `WOOD`, `ORE`, `FISHING` ou `CONSTRUCTION`. |
| `/terresliees village <village> autonomous <true\|false>` | Rend un village autonome (son gouverneur décide chaque jour ses contrats) ou en fait une colonie de joueur (son bras droit conseille, le joueur décide). Par défaut : vraies colonies = joueur, villages de test = autonomes. |
| `/terresliees village <village> proposals` | Propositions en attente pour une colonie de joueur : recommandations du bras droit (avec son conseil) et offres des gouverneurs des villages autonomes, avec leur numéro et les jours restants avant expiration (3 par défaut). Les responsables de la colonie reçoivent aussi un message à chaque nouvelle proposition. |
| `/terresliees village <village> proposal <n> accept` | Accepte la proposition n : le partenaire vérifie qu'il est toujours d'accord (stock, trésor, relation), puis le contrat est signé. |
| `/terresliees village <village> proposal <n> refuse` | Refuse la proposition n (sans effet sur la relation). |
| `/terresliees village <village> advise` | Demande tout de suite au bras droit sa recommandation (en plus de celle de chaque jour). |
| `/terresliees village <village> delegate <true\|false>` | Délégation : le bras droit d'une colonie de joueur décide seul, comme un gouverneur (désactivée par défaut). |
| `/terresliees village <village> decide` | Fait prendre tout de suite au gouverneur d'un village autonome sa décision du jour (en plus de celle de chaque jour) : sa proposition et la réponse du partenaire. La dernière décision apparaît aussi dans `info`. |
| `/terresliees village <village> crafters` | Artisans du village (forgeron, cuisinier, boulanger…) et nombre de recettes que chacun peut faire par jour, puis ce qui a été fabriqué le dernier jour. |
| `/terresliees village <village> craft <métier> <recettes>` | Fait travailler tout de suite un artisan fictif de ce métier (ex. `minecolonies:blacksmith 8`), avec les vraies recettes et les vrais stocks du village. Pratique pour tester avec un village de test. |
| `/terresliees village <village> project` | Autonomie du village : son projet de construction (bâtiment à améliorer, niveau visé, besoin), les bâtiments MineColonies lus, et pour chaque besoin les notes « produire » et « importer » et le projet possible. Seul un village autonome reçoit un projet. |
| `/terresliees village <village> project clear` | Abandonne le projet du village (le gouverneur pourra en choisir un autre). |
| `/terresliees village <village> project start` | *Essai 9c.* Lance dans MineColonies l'ordre d'amélioration du projet du village (comme le bouton « Améliorer » de la cabane, sans joueur). Village autonome uniquement : on ne construit jamais à la place du joueur. |
| `/terresliees village <village> site` | *Étapes 9c et 9d.* Lance tout de suite la vérification que le mod fait toutes les minutes pour un village autonome chargé : chantier du projet, atelier (fabrique ce qui manque au bâtisseur, y compris les blocs Domum Ornamentum), dépôt des matériaux, commandes aux voisins, nourriture des ouvriers affamés. Affiche ce qui a été fait et ce qui attend (avec ce qu'il faudrait au stock). Village autonome uniquement. |
| `/terresliees village <village> supplybuilder` | *Essai 9c.* Lit les requêtes ouvertes de chaque bâtisseur qui a un chantier (ce qu'affiche sa fenêtre de requêtes) et, pour chacune que le stock virtuel peut couvrir, dépose les objets dans sa cabane (ses étagères d'abord, puis le bloc de la cabane, comme MineColonies) puis marque la requête comme remplie, comme le bouton « donner » de MineColonies. Elle dépose aussi d'avance tout le paquet de matériaux en cours du bâtisseur (sa prochaine étape de construction), moins ce qui est déjà dans la cabane ou sur lui, pour qu'il n'attende pas chaque bloc un par un. Les objets sont retirés du stock virtuel. Affiche aussi ce qui manque et les blocs spéciaux laissés à l'atelier (9d). Village autonome uniquement. |
| `/terresliees village <village> supplybuilder diag` | *Essai 9c.* Diagnostic sans rien déposer : position de la cabane du bâtisseur, chantier, bloc chargé, paquet de matériaux en cours, et pour chaque requête ouverte du bâtisseur l'objet choisi dans le stock virtuel. Aussi écrit dans la console (`[supplybuilder]`). |
| `/terresliees village <village> supplybuilder citizen` | *Essai 9c, plan B.* Comme `supplybuilder`, mais dépose dans l'inventaire du PNJ bâtisseur. |
| `/terresliees village <village> growth` | Croissance du village : rang (avant-poste, hameau, bourg, ville ; il ne redescend jamais), rang que permettent les bâtiments et plafond qui en découle, saturation (points de logement perdus près du plafond), refus des migrants au plafond, et ce qui manque pour le rang suivant (habitants et bâtiments). |
| `/terresliees village <village> migrations` | Migrations du village : accueil possible d'un migrant (auberge et visiteurs, hôtel de ville, lits), chance de départ par adulte et par jour (selon le bien-être ; personne ne part avant le rang de hameau, 30 habitants), villages où ses habitants pourraient partir avec leur note (bien-être gagné, relation, distance), et les dernières migrations notées (départs et arrivées, avec leur issue). |
| `/terresliees village <village> migrate <habitant> <colonie>` | Test : fait partir tout de suite l'habitant n° `<habitant>` vers la colonie n° `<colonie>` (même dimension), sans tirage ni choix de destination, mais avec les vraies règles d'arrivée : visiteur à l'auberge s'il y a de la place, sinon nouvel habitant à l'hôtel de ville s'il reste un lit, sinon il reste chez lui. Affiche ses compétences au départ et celles du nouvel arrivant, pour vérifier la recopie. Colonies réelles seulement. |
| `/terresliees village <village> needs` | Besoins de base du village, et variété de ses repas (familles mangées ou absentes, stock de chacune) : pour chaque catégorie (nourriture, bois, outils par défaut), stock visé (habitants × quantité par habitant), stock, manque, ce que les contrats doivent encore livrer et surplus ; puis toutes les ressources qu'il peut vendre (surplus après stock visé, réserve de prudence du gouverneur et stock réservé aux contrats). |
| `/terresliees village <village> population <habitants> [producteurs]` | Fixe le nombre d'habitants d'un village de test, qui n'a pas de colonie (pour lui donner des besoins), et en option son nombre de producteurs (usure des outils). *Village de test uniquement : pour une colonie, c'est MineColonies qui compte.* |
| `/terresliees village <village> journal [nombre]` | Journal du village (les 15 dernières entrées, ou `nombre`) : contrats signés, en défaut, rompus ou terminés, commandes livrées, changements d'état des relations (alliance, tension, embargo, conflit), successions du gouverneur ou du bras droit, nouveaux rangs, migrations. Les nouvelles d'autres villages portent leur jour d'arrivée par messager ; la fin de la liste montre les nouvelles encore en route. |
| `/terresliees village <village> relations` | Villages connus, avec la jauge de relation (−100 à +100) et l'état (allié, neutre, tendu, embargo, conflit), puis la réputation de chaque joueur. |
| `/terresliees village <village> relation <autreVillage> set <valeur>` | Fixe la relation entre les deux villages (−100 à +100). S'ils ne se connaissaient pas, ils se rencontrent. `autreVillage` : numéro de colonie, ou numéro négatif d'un village de test. |
| `/terresliees village <village> relation <autreVillage> add <valeur>` | Ajoute (ou retire, valeur négative) des points à la relation. |
| `/terresliees village <village> relation <autreVillage> forget` | Les deux villages ne se connaissent plus. |
| `/terresliees village <village> reputation <joueur> set <valeur>` | Fixe la réputation d'un joueur auprès du village (−100 à +100). |
| `/terresliees village <village> wellbeing` | Recalcule tout de suite le bien-être et détaille chaque jauge avec ses chiffres (satiété moyenne, logés, malades, gardes, adultes avec un métier, paie du dernier jour). *Colonie réelle uniquement.* |
| `/terresliees village <village> citizen <numéro> age <années>` | Change l'âge d'un habitant (numéro donné par `citizens`), par exemple `age 65` pour en faire un ancien, ou `age 1100` pour qu'il meure de vieillesse à coup sûr au prochain `/terresliees runday` (âge maximum 2000). Un habitant adulte pour MineColonies ne peut pas avoir moins de 18 ans : il y revient au prochain passage. |
| `/terresliees village <village> governor` | Fiche du gouverneur : nom, âge et risque de mort de vieillesse par jour, traits de 0 à 100 (ambition, prudence, générosité, agressivité), priorité et personnalité (déduite des traits). |
| `/terresliees village <village> governor reroll` | Remplace le gouverneur par un nouveau, tiré au hasard. |
| `/terresliees village <village> governor age <années>` | Change l'âge du gouverneur (par exemple `age 80` pour tester la mort de vieillesse avec `/terresliees runday`). |
| `/terresliees village <village> governor succession` | Le gouverneur laisse tout de suite sa place à un successeur, qui hérite de ses traits (± 15) avec une nouvelle priorité, un nouveau nom et un âge de 25 à 45 ans. |
| `/terresliees village <village> governor rename <nom>` | Renomme le gouverneur. |
| `/terresliees village <village> governor trait <trait> <0-100>` | Change un trait : `ambition`, `prudence`, `generosity` ou `aggressiveness`. La personnalité est recalculée. |
| `/terresliees village <village> governor priority <priorité>` | Change la priorité : `wealth` (richesse), `power` (puissance), `knowledge` (savoir) ou `wellbeing` (bien-être). |
| `/terresliees village <village> analyze` | Relance l'analyse du terrain autour de la colonie (utile après un changement de configuration). Refusée si les chunks ne sont pas chargés. *Colonie réelle uniquement.* |

Les **productions** ne se modifient pas à la main : elles sont recalculées à partir des ouvriers, de leurs outils et de leur nourriture.

## Économie

| Commande | Description |
| --- | --- |
| `/terresliees season` | Affiche la saison du monde (avec Serene Seasons), le jour dans la saison, ou pourquoi il n'y en a pas. |
| `/terresliees season printemps\|ete\|automne\|hiver [jour]` | Pour les tests : fait croire aux villages qu'on est ce jour de la saison (1 à 24), même sans Serene Seasons. Le monde ne change pas d'aspect. Effet au prochain jour d'économie (`runday`). Oublié à l'arrêt du serveur. |
| `/terresliees season clear` | Revient à la vraie saison du monde. |
| `/terresliees runday` | Fait tourner tout de suite une journée d'économie pour tous les villages : production dans les stocks, PIB et impôts, salaires et dépenses. Détails dans les logs. |
| `/terresliees contract continuous <vendeur> <acheteur> <objet> <parJour> <jours> [prix unitaire]` | Signe un contrat continu : le vendeur livre `parJour` objets chaque jour pendant `jours` jours, au prix fixé (par défaut le prix d'export du vendeur aujourd'hui). Les deux villages doivent se connaître, sans embargo ; l'acheteur doit avoir une place de marchand libre à son comptoir (sauf village de test). |
| `/terresliees contract exchange <villageA> <villageB> <objetA> <parJourA> <objetB> <parJourB> <jours>` | Signe un échange mutuel : chaque jour, A donne `parJourA` objets A et B donne `parJourB` objets B, chacun à son prix d'export d'aujourd'hui ; seule la différence de valeur est payée. Tout ou rien chaque jour. Prend une place de marchand dans chaque comptoir. |
| `/terresliees contract order <vendeur> <acheteur> <objet> <total> [prix unitaire]` | Passe une commande directe : livrée tout de suite autant que possible (sans toucher au stock réservé aux contrats continus), puis chaque jour jusqu'à être complète ; fermée sans pénalité après 10 jours. Ne prend pas de place de marchand. |
| `/terresliees contract list [village]` | Contrats en cours (tous, ou ceux d'un village avec ses places de marchands utilisées) : type, quantités, prix, jours faits, défauts de suite et au total. |
| `/terresliees contract cancel <numéro> <village>` | Le village annule le contrat : il prend fin tout de suite et compte comme une rupture (−15 de relation). |
| `/terresliees trade <vendeur> <acheteur> <objet> <quantité> [prix unitaire]` | Échange entre deux villages (colonies ou villages de test). Sans prix, c'est le prix d'export du vendeur, qui dépend de son stock et de sa demande. Chaque vente compte dans la demande du vendeur. Le stock et l'argent bougent ensemble, ou rien ne bouge. Refusé en cas d'embargo ou de conflit entre les deux villages ; s'ils se connaissent, chaque échange ajoute 1 point à leur relation. Exemples : `/terresliees trade 1 -1 minecraft:oak_log 10` (prix d'export), `/terresliees trade 1 -1 minecraft:oak_log 10 5` (5 par bûche). |
| `/terresliees value <objet>` | Valeur de base d'un objet, la ligne de configuration d'où elle vient (ex. `8 (#c:ores/iron)`), son prix intérieur et son prix d'export de référence (sans l'effet de l'offre et de la demande ; voir `prices` pour un village). |

## Villages de test

Villages fictifs, sans colonie MineColonies, pour tester les échanges. Ils ont un numéro négatif, le trésor de départ, aucun stock, aucune ressource naturelle, et ne produisent rien.

| Commande | Description |
| --- | --- |
| `/terresliees testvillage create` | Crée un village de test avec un nom tiré au hasard et affiche son numéro. |
| `/terresliees testvillage create <nom>` | Crée un village de test avec ce nom. |
| `/terresliees testvillage list` | Liste les villages de test de la dimension (numéro, nom, trésor). |
| `/terresliees testvillage remove <numéro>` | Supprime un village de test (numéro négatif). |

## Villages virtuels

Villages de départ qui n'existent encore qu'en chiffres, sans colonie MineColonies (phase 4, étape 0a). Leurs ouvriers sont fictifs, mais ils produisent, sont payés, consomment et commercent comme les autres villages autonomes. Leur population reste fixe tant qu'ils sont virtuels. Ils ont un numéro à partir de `-1000` (`-1000`, `-1001`…) et se désignent comme les autres villages : `/terresliees village -1000 info`.

| Commande | Description |
| --- | --- |
| `/terresliees virtual profiles` | Liste les profils de la configuration (habitants, niveau du comptoir, trésor, ouvriers). |
| `/terresliees virtual create <profil> <x> <z>` | Crée un village virtuel de ce profil, centré en x, z, avec un nom tiré au hasard. La hauteur du sol et les biomes viennent du générateur du monde : aucun chunk n'est chargé. Le village reçoit ses stocks et son trésor de départ, puis rencontre ses voisins proches. |
| `/terresliees virtual create <profil> <x> <z> <nom>` | Pareil, avec ce nom. |
| `/terresliees virtual list` | Liste les villages virtuels de la dimension (numéro, nom, profil, habitants, position, biome, spécialité, villages connus, trésor) et dit si les villages de départ sont générés. |
| `/terresliees virtual site <x> <z>` | Dit si un village pourrait être fondé à cet endroit et, sinon, pourquoi (eau, pente, biome, trop près d'un autre village). |
| `/terresliees virtual generate` | Lance tout de suite la génération des villages de départ autour de la première colonie de joueur. Elle se lance normalement toute seule, une fois par monde. |
| `/terresliees virtual generate <x> <z>` | Pour les essais : génère les deux couronnes autour de cette position, même si le monde a déjà ses villages de départ. |

Pour supprimer un village virtuel de test : `/terresliees testvillage remove <numéro>`.

## Commandes de développement

À lancer dans un terminal, dans le dossier du projet (`gradlew.bat` sous PowerShell, `./gradlew` sous Git Bash).

| Commande | Description |
| --- | --- |
| `gradlew build` | Compile le mod ; le fichier `.jar` est dans `build/libs/`. |
| `gradlew runClient` | Lance le jeu avec le mod (dossier `run/`). |
| `gradlew runGameTestServer` | Lance les tests automatiques sur un serveur sans fenêtre (dossier `run-gametest/`, configuration par défaut) et affiche `All N required tests passed` ou le test qui a échoué. |

# Architecture de Hybrid Coach

Application Android native, Kotlin, Compose Material 3, MVVM et Navigation Compose. L’injection du dépôt local passe par `CoachApplication`. Le carnet est local. Le dialogue IA utilise la connexion fournisseur choisie par le coureur.

## Données

Room constitue la source de vérité. Les identifiants UUID restent stables. Les dates sportives sont des dates civiles ISO (`LocalDate`), sans conversion de fuseau ; les débuts, fins et échéances de repos sont des instants en millisecondes.

- `exercises` : bibliothèque de référence et exercices personnels ; les noms, muscles et paramètres sont copiés dans chaque plan.
- `templates` : modèles réutilisables contenant un plan sérialisé.
- `goals` et `preparations` : objectifs et périodes, avec clé étrangère restrictive.
- `workouts` : occurrences planifiées, avec association facultative à une préparation et identifiant de série récurrente.
- `subGoals` : périodes personnalisées d’une préparation, pouvant se chevaucher.
- `workoutSubGoals` : liaison plusieurs-à-plusieurs, indexée avec suppression en cascade. Le dépôt impose la cohérence avec la préparation de la séance.
- `results` : résultat propre à une occurrence, avec séries, intervalles, ressenti et horodatages. Suppression en cascade seulement après suppression explicite de la séance.

Les plans de musculation et les arbres d’étapes sont des agrégats JSON versionnés par le schéma applicatif, dans des colonnes Room. Ce choix réduit les jointures et rend les instantanés indépendants. Les relations entre agrégats restent des clés étrangères SQL. Il n’y a pas de table séparée par série ou étape ; les statistiques parcourent les agrégats locaux.

Les occurrences créées depuis un modèle copient son contenu. Modifier un modèle ne modifie aucune occurrence. Les allures calculées depuis le profil sont résolues lors de l’enregistrement d’une séance ; les résultats historiques restent indépendants des changements de profil. Les séances commencées ou terminées ne permettent plus de réécrire le plan : il faut les dupliquer. Leurs résultats peuvent être corrigés.

## Écritures et reprise

`CoachViewModel` met les commandes dans une file FIFO. Les mises à jour de résultats lisent puis modifient le dernier résultat à l’intérieur d’une transaction Room. Cela évite qu’une modification de charge écrase une modification de répétitions. Chaque changement de champ est envoyé à la base ; une barre indique les écritures en cours, et les erreurs restent visibles.

La séance en cours, les séries validées et les échéances de repos survivent à la fermeture du processus. Le chrono est calculé à partir des horodatages conservés et inclut les interruptions. Les brouillons des éditeurs survivent aux recréations d’activité via `rememberSaveable` ; ils ne sont pas des séances persistées avant validation.

DataStore conserve le profil sportif et le thème. Les zones sont définies par l’utilisateur, sans formule physiologique imposée. Les saisies numériques acceptent la virgule décimale.

## Répétitions et récurrences

L’arbre d’étapes, disponible dans tous les sports sauf le repos, supporte cinq niveaux de répétition, avec une limite de 10 000 étapes développées par séance. Cette borne empêche les expansions accidentelles démesurées. Les flèches réordonnent les éléments à l’intérieur d’un même niveau ; pour changer de bloc, recréer l’étape dans le bloc voulu.

Les récurrences hebdomadaires sont matérialisées entre deux dates inclusives. Une opération couvre au maximum dix ans, sans horizon global du calendrier. Modifier les occurrences futures n’affecte que les statuts prévue/reportée et applique le décalage de date à partir de l’occurrence sélectionnée. Une copie de semaine conserve le plan et l’association à la préparation, sans performances ni notes de résultat. Les doublons de planification volontaires sont autorisés.

## Calculs

- Allure en secondes par kilomètre = 3600 / vitesse en km/h.
- Temps cible = distance en mètres / 1000 × allure.
- % VMA : vitesse cible = VMA × pourcentage / 100.
- Les plages et zones d’allure utilisent leur milieu pour estimer la distance ou la durée prévue. Les bornes d’origine sont conservées et affichées.
- Les étapes sans distance calculable ne contribuent pas au kilométrage prévu. Les données réelles manquantes ne sont pas estimées.
- Seules les séances terminées ou partielles contribuent aux statistiques réelles.
- Le volume de force est la somme des charges saisies × répétitions des séries cochées. Le poids du corps n’est pas ajouté.
- Epley : charge × (1 + répétitions / 30), pour 2 à 12 répétitions ; une répétition utilise directement la charge. Estimation réservée aux modes standard et unilatéral, hors poids du corps, lesté et assisté.
- Une série est attribuée uniquement au muscle principal. La fréquence est le nombre de séances contenant des séries cochées de ce muscle / nombre de semaines affichées.

## Exports

Le document intermédiaire `PreparationDocument` est partagé par les sorties JSON et PDF. Le JSON porte un identifiant de format et une version `2`. Les notes privées sont retirées récursivement des plans, objectifs et résultats si elles sont décochées. La description publique de séance reste incluse. Les séances associées hors période sont également exportées.

Le PDF est généré par PDFBox-Android, avec pagination, police Liberation Sans intégrée et découpage du texte selon les métriques de la police. Les caractères sans glyphe sont remplacés par `?` dans le PDF ; le JSON conserve l’Unicode original. Les fichiers restent dans le cache privé ; le partage utilise `FileProvider`, une URI `content://` et une autorisation de lecture temporaire. Aucun accès général au stockage n’est demandé.

## Évolutions et migrations

La base est à la version **4**. Les migrations `MIGRATION_2_3` et `MIGRATION_3_4` ajoutent respectivement les reçus et les informations nécessaires à l’annulation des changements du coach. `MIGRATION_1_2` ajoute les tables des sous-objectifs et des associations sans altérer les tables existantes. Elle est enregistrée dans `CoachApplication` et vérifiée avec un fichier SQLite réellement créé selon le schéma 1. Les schémas sont conservés dans `app/schemas`. Aucun effacement destructif automatique n’est configuré.

Les nouveaux champs sérialisés possèdent des valeurs par défaut. `RunningStep.recovery`, facultatif, représente une récupération entre les répétitions uniquement ; les anciens enfants de type récupération conservent leur sémantique. Les calculs, le développement des intervalles, l’affichage et les exports parcourent cette structure. Une copie renouvelle tous les identifiants d’instance, y compris ceux des enfants et récupérations.

`PlanningScreen` et le calendrier classique observent le même `CoachState` issu de Room. Les opérations de déplacement, copie et association passent par les transactions du dépôt. Les sous-objectifs sont indépendants des dates de séance : déplacer une séance ne modifie pas automatiquement ses liens. Les dates de début/fin d’un sous-objectif sont inclusives ; elles peuvent dépasser la préparation et la frise étend son axe en conséquence. Voir [le guide de planification](PLANIFICATION.md).

Un futur import Garmin/Strava peut passer par un adaptateur transformant l’activité distante en `WorkoutResult` et `IntervalLog`, puis utiliser les transactions du dépôt. Aucun SDK de fournisseur n’est couplé à l’interface actuelle.


## Coach personnel

L’application ouvre **Mon coach** depuis les écrans principaux et le détail d’une préparation. Il conseille sur trois situations courantes et propose jusqu’à trois sorties faciles sur les sept prochains jours. La génération prend en compte les dates saisies, les séances déjà présentes, la durée confortable déclarée et les durées récentes renseignées. DataStore garde le jour préféré de sortie d’endurance. L’utilisateur peut ignorer cette préférence dans l’écran, la modifier ou l’effacer.

L’aperçu porte une empreinte des séances de la période. `CoachRepository.applyCoachDraft` compare le calendrier courant et applique les séances et leur reçu dans une seule transaction. Une reprise avec le même identifiant rend le reçu existant. L’onglet de planification guidée fonctionne avec des règles locales. Voir [le plan du coach personnel](AGENT_IA.md).


Le dialogue libre transmet un contexte sportif borné avec les souvenirs actifs autorisés. La fenêtre de conversation vit en mémoire et les brouillons, souvenirs et suivis choisis sont persistés localement. Le dialogue peut produire un conseil, un brouillon de séances et de phases, ou une proposition de souvenir. Les modifications futures canalisées par l’aperçu gardent les identifiants et les relations existantes. L’application valide et applique le lot dans Room. L’annulation vérifie les séances, liens, résultats et objets associés avant de restaurer les lignes précédentes.

Android peut appeler directement OpenAI après connexion ChatGPT, ou utiliser la passerelle HTTPS pour les API et la facturation liée à Claude Console. Les clés API et l’identité de service Claude restent sur la passerelle. Les conditions de déploiement et les variables attendues figurent dans [le guide de la passerelle](../coach-gateway/README.md).

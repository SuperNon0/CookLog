# Importer tes propres recettes

🇬🇧 **[English version](RECIPES.en.md)**

Camybrith Cooking sait convertir pour le Smart des recettes **que tu possèdes**, écrites pour un
Thermomix : les vitesses, températures, Varoma et pétrin sont adaptés automatiquement, et chaque
réglage modifié est marqué « à vérifier ». Elles apparaissent dans un onglet à part et ne sont
jamais effacées par la synchronisation des recettes Lidl.

Le projet ne fournit aucune recette et n'explique pas comment en récupérer sur un site : utilise
uniquement des recettes que tu as le droit de copier (les tiennes, celles de tes proches…).

Pour écrire tes recettes, utilise RecipeLog (voir plus bas), ou un fichier `data.json` envoyé par ADB.
L'éditeur de recettes web du robot est retiré depuis CookLog 1.9.0 ; les recettes déjà écrites restent.

## Le format du fichier `data.json`

Une liste d'objets. Chaque objet a un identifiant (`id`) et une recette au format
[schema.org Recipe](https://schema.org/Recipe) dans `schema`. Les réglages du robot sont écrits
dans le texte des étapes, **entre `<nobr>` et `</nobr>`**, séparés par des barres obliques.

```json
[
  {
    "id": "soupe1",
    "title": "Soupe de carottes",
    "author": "Mamie",
    "ingredients": ["300 g de carottes", "500 g d'eau", "1 pincée de sel"],
    "tags": ["végétarien"],
    "schema": {
      "name": "Soupe de carottes",
      "recipeYield": "4 portions",
      "prepTime": "PT10M",
      "totalTime": "PT35M",
      "recipeCategory": ["Soupes"],
      "recipeInstructions": [
        {"@type": "HowToStep", "text": "Mettre les carottes dans le bol et hacher <nobr>5 sec/vitesse 5</nobr>."},
        {"@type": "HowToStep", "text": "Ajouter l'eau et cuire <nobr>20 min/100°C/vitesse 1</nobr>. Mixer <nobr>1 min/vitesse 5-10</nobr>."}
      ]
    }
  }
]
```

Champs facultatifs : `title` (sinon `schema.name`), `author`, `ingredients` (sinon
`schema.recipeIngredient`), `tags`, `rating_score`, `rating_count`. Les étapes peuvent être
regroupées en sections (`HowToSection` avec `name` et `itemListElement`).

Réglages reconnus, par exemple : `15-30 sec/vitesse 7`, `10 min/100°C/vitesse 1`,
`20 min/Varoma/vitesse 1`, `Pétrin/2 min`, `Turbo/0.5 sec/3-5 fois`. Une fourchette de temps
devient la durée la plus courte ; un réglage sans durée est laissé « à régler à la main ».

### Réglages du Monsieur Cuisine et pesées (facultatif)

Au lieu d'un réglage Thermomix dans le texte, une étape peut porter le réglage du Monsieur Cuisine
lui-même, dans un champ `machine`, une pesée, dans un champ `weigh`, ou un minuteur sans le robot, dans un champ `timer`. Par exemple :

```json
{"@type": "HowToStep", "text": "Cuire le riz.", "machine": {"program": "manuel", "seconds": 1200, "speed": 1, "tempC": 100, "reverse": true}},
{"@type": "HowToStep", "text": "Ajouter le riz.", "weigh": {"label": "riz", "grams": 300}},
{"@type": "HowToStep", "text": "Laisser reposer.", "timer": {"seconds": 900}}
```

- `program` : `manuel`, `petrir`, `vapeur`, `rissoler`, `turbo`, et sur le Smart `mixer`,
  `smoothie`, `sous-vide`, `mijoter`, `fermenter`, `bouilloire`, `riz`, `oeufs`.
- `seconds` : une durée précise (pas de fourchette). `tempC` : 0 (sans chauffe) ou de 40 à 130 °C
  de 5 en 5 en cuisson manuelle ; les programmes du Smart ont leur propre plage (la vapeur est
  toujours à 120 °C).
- `speed` : de 1 à 10 en cuisson manuelle, 3 au plus en chauffe ou en sens inverse, 4 avec le
  fouet (`"accessory": "whisk"`), et 10 min au plus au-delà de la vitesse 6. `pulses` : impulsions
  turbo (1 à 20).
- `preheat` (vapeur seulement) : `true` pour 10 min de préchauffage avant la durée, `false` pour
  partir tout de suite. Sans ce champ, l'appli pose la question au lancement.
- `weigh.grams` : de 1 à 5000 g. L'appli affiche la balance à cette étape.
- `timer.seconds` : de 1 s à 24 h. Le robot sonne à la fin, moteur et chauffe arrêtés. Une étape a
  au plus un champ parmi `machine`, `weigh` et `timer`.

Un réglage que le robot refuserait est marqué « à vérifier » à l'import.

## Les photos (facultatif)

Un dossier `images/` à côté de `data.json`, avec une photo JPEG par recette nommée d'après son
identifiant : `images/soupe1.jpg`.

## Envoyer et importer

```
~/platform-tools/adb -s 192.168.1.42:5555 shell mkdir -p /sdcard/Android/data/app.toque/files/import
~/platform-tools/adb -s 192.168.1.42:5555 push data.json images /sdcard/Android/data/app.toque/files/import/
```

Puis dans l'appli : **Réglages**, **Recettes d'autres robots**, **Importer les recettes** (ou
rouvre l'appli). Pour mettre à jour, renvoie le fichier : les recettes sont remplacées, les
favoris gardés.

**Relis toujours les étapes « à vérifier » avant de les lancer** : la conversion respecte les
limites de sécurité du Smart, mais un Thermomix et un Monsieur Cuisine ne se comportent pas
exactement pareil.

## Recettes de ton site RecipeLog

L'onglet **RecipeLog** montre les recettes du dossier « CookLog » de ton site RecipeLog (module
CookLog allumé). Le robot en garde une copie : elles marchent sans Internet.

1. Sur le robot : **Réglages**, **RecipeLog**, écris l'adresse de ton site puis **Relier**.
2. Scanne le QR code avec ton téléphone, compare le code affiché, puis accepte dans RecipeLog. Le QR
   code sert une seule fois, pendant 5 minutes, et ne contient pas la clé du robot.
3. Les recettes arrivent, puis se mettent à jour toutes les 15 min ou avec le bouton de l'onglet.

Selon les droits donnés au robot dans RecipeLog :

* **Créer et modifier** : bouton **Nouvelle**, ou le crayon sur la fiche. Sans Internet, le brouillon
  reste sur le robot. Si la recette a changé entre-temps dans RecipeLog, le robot montre les deux
  versions et tu choisis.
* **Ouvrir sur le robot** : la recette s'ouvre à sa première étape, aux quantités choisies. Rien ne
  démarre : le départ se fait toujours sur le robot. L'ordre est refusé si le robot est en marche.
* **État du robot** : programme, temps restant et étape en cours sont envoyés à RecipeLog.

Le robot n'accepte que HTTPS et n'envoie sa clé qu'à ce site. **Couper la liaison** efface la clé et
garde les recettes déjà reçues.

# Importing your own recipes

🇫🇷 **[Version française](RECETTES.md)**

Camybrith Cooking can convert for the Smart recipes **that you own**, written for a Thermomix:
speeds, temperatures, Varoma and dough mode are adapted automatically, and every changed setting
is flagged "to check". They show up in a separate tab and are never erased by the Lidl recipe sync.

The project ships no recipes and does not explain how to get them from any website: only use
recipes you are allowed to copy (your own, your family's…).

To write your recipes, use RecipeLog (see below) or a `data.json` file sent over ADB. The robot's web
recipe editor was removed in CookLog 1.9.0; recipes already written are kept.

## The `data.json` file format

A list of objects. Each object has an identifier (`id`) and a recipe in
[schema.org Recipe](https://schema.org/Recipe) format under `schema`. Robot settings are written in
the step text, **between `<nobr>` and `</nobr>`**, separated by slashes. The settings syntax is the
French one (`vitesse` = speed).

```json
[
  {
    "id": "soup1",
    "title": "Carrot soup",
    "author": "Grandma",
    "ingredients": ["300 g carrots", "500 g water", "1 pinch of salt"],
    "tags": ["vegetarian"],
    "schema": {
      "name": "Carrot soup",
      "recipeYield": "4 servings",
      "prepTime": "PT10M",
      "totalTime": "PT35M",
      "recipeCategory": ["Soups"],
      "recipeInstructions": [
        {"@type": "HowToStep", "text": "Put the carrots in the bowl and chop <nobr>5 sec/vitesse 5</nobr>."},
        {"@type": "HowToStep", "text": "Add the water and cook <nobr>20 min/100°C/vitesse 1</nobr>. Blend <nobr>1 min/vitesse 5-10</nobr>."}
      ]
    }
  }
]
```

Optional fields: `title` (otherwise `schema.name`), `author`, `ingredients` (otherwise
`schema.recipeIngredient`), `tags`, `rating_score`, `rating_count`. Steps can be grouped into
sections (`HowToSection` with `name` and `itemListElement`).

Recognized settings, for example: `15-30 sec/vitesse 7`, `10 min/100°C/vitesse 1`,
`20 min/Varoma/vitesse 1`, `Pétrin/2 min` (dough mode), `Turbo/0.5 sec/3-5 fois` (times). A time
range becomes the shortest duration; a setting without a duration is left "to set by hand".

### Monsieur Cuisine settings and weighing (optional)

Instead of a Thermomix setting in the text, a step can carry the Monsieur Cuisine setting itself,
in a `machine` field, a weighing, in a `weigh` field, or a timer without the
robot, in a `timer` field. For example:

```json
{"@type": "HowToStep", "text": "Cook the rice.", "machine": {"program": "manuel", "seconds": 1200, "speed": 1, "tempC": 100, "reverse": true}},
{"@type": "HowToStep", "text": "Add the rice.", "weigh": {"label": "rice", "grams": 300}},
{"@type": "HowToStep", "text": "Let it rest.", "timer": {"seconds": 900}}
```

- `program`: `manuel`, `petrir`, `vapeur`, `rissoler`, `turbo`, and on the Smart `mixer`,
  `smoothie`, `sous-vide`, `mijoter`, `fermenter`, `bouilloire` (heat water), `riz` (rice), `oeufs` (eggs).
- `seconds`: one exact duration (no range). `tempC`: 0 (no heating) or 40 to 130 °C in steps of 5
  for manual cooking; the Smart programs have their own range (steam is always 120 °C).
- `speed`: 1 to 10 in manual cooking, 3 at most when heating or in reverse, 4 with the whisk
  (`"accessory": "whisk"`), and 10 min at most above speed 6. `pulses`: turbo pulses (1 to 20).
- `preheat` (steam only): `true` for 10 min of preheating before the duration, `false` to start right
  away. Without this field, the app asks when starting.
- `weigh.grams`: 1 to 5000 g. The app shows the scale at that step.
- `timer.seconds`: 1 s to 24 h. The robot rings at the end, motor and heating off. A step has at most
  one of `machine`, `weigh` and `timer`.

A setting the robot would refuse is marked "to check" at import.

## Photos (optional)

An `images/` folder next to `data.json`, with one JPEG photo per recipe named after its
identifier: `images/soup1.jpg`.

## Sending and importing

```
~/platform-tools/adb -s 192.168.1.42:5555 shell mkdir -p /sdcard/Android/data/app.toque/files/import
~/platform-tools/adb -s 192.168.1.42:5555 push data.json images /sdcard/Android/data/app.toque/files/import/
```

Then in the app: **Settings**, **Recipes from other machines**, **Import recipes** (or reopen the
app). To update, send the file again: recipes are replaced, favorites kept.

**Always read the "to check" steps before starting them**: the conversion respects the Smart's
safety limits, but a Thermomix and a Monsieur Cuisine do not behave exactly the same.

## Recipes from your RecipeLog site

The **RecipeLog** tab shows the recipes in the "CookLog" folder of your RecipeLog site (with its
CookLog module turned on). The robot keeps a copy: they work offline.

1. On the robot: **Settings**, **RecipeLog**, type your site's address, then **Link**.
2. Scan the QR code with your phone, compare the code shown, then accept in RecipeLog. The QR code
   works once, for 5 minutes, and does not contain the robot's key.
3. The recipes arrive, then update every 15 min or with the button in the tab.

Depending on the rights given to the robot in RecipeLog:

* **Create and edit**: the **New** button, or the pencil on the recipe page. Offline, the draft stays
  on the robot. If the recipe changed in RecipeLog in the meantime, the robot shows both versions and
  you choose.
* **Open on the robot**: the recipe opens at its first step, with the chosen quantities. Nothing
  starts: starting is always done on the robot. The request is refused while the robot is running.
* **Robot status**: program, time left and current step are sent to RecipeLog.

The robot only accepts HTTPS and sends its key to that site only. **Unlink** deletes the key and keeps
the recipes already received.

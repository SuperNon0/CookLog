# Créer ta clé et signer CookLog

Android n'accepte une mise à jour que si elle porte la même signature. Sur CookLog, la clé fait plus : seule
une appli signée comme le pilote peut commander le moteur. Celle du dépôt (`app/signature/toque.p12`) est
**publique**, donc à ne pas utiliser sur ton robot.

Règles : la clé et son mot de passe ne vont **jamais** dans un message, une photo, le dépôt ou un dossier
synchronisé en ligne. Si tu perds la clé, il faudra désinstaller CookLog pour en changer.

Tout se fait dans **Ubuntu** sur le PC Windows (guide, étape 1.5). Compte 5 Go libres.

## 1. Installer les outils (une fois)

```
sudo apt update && sudo apt install -y openjdk-17-jdk-headless unzip curl &&
mkdir -p ~/android-sdk/cmdline-tools && cd ~/android-sdk/cmdline-tools &&
curl -LO https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip &&
unzip -q commandlinetools-linux-11076708_latest.zip && mv cmdline-tools latest &&
export ANDROID_HOME=~/android-sdk &&
~/android-sdk/cmdline-tools/latest/bin/sdkmanager --licenses &&
~/android-sdk/cmdline-tools/latest/bin/sdkmanager "platforms;android-34" "build-tools;34.0.0"
```

Réponds `y` aux licences.

## 2. Créer la clé (une seule fois)

```
mkdir -p ~/cle-cooklog && chmod 700 ~/cle-cooklog &&
keytool -genkeypair -keystore ~/cle-cooklog/cooklog.p12 -storetype PKCS12 \
  -alias cooklog -keyalg RSA -keysize 4096 -validity 10950 -dname "CN=CookLog"
```

Choisis un mot de passe long. Rien ne s'affiche quand tu le tapes, c'est normal.

**Sauvegarde, tout de suite :** branche une clé USB, ouvre le dossier de la clé dans Windows avec
`cd ~/cle-cooklog && explorer.exe .`, puis copie `cooklog.p12` dessus. Recommence sur un second support,
rangé ailleurs. Mets le mot de passe dans ton gestionnaire de mots de passe, pas avec la clé.

Vérifie chaque copie avant de t'y fier. Recopie le fichier de la clé USB dans `C:\MCS\verif`, puis dans
Ubuntu :

```
cmp /mnt/c/MCS/verif/cooklog.p12 ~/cle-cooklog/cooklog.p12 && echo "copie OK" &&
keytool -list -keystore /mnt/c/MCS/verif/cooklog.p12; \
rm /mnt/c/MCS/verif/cooklog.p12
```

À la deuxième commande, **reprends le mot de passe dans ton gestionnaire**, pas de mémoire. Elle doit
afficher une ligne `cooklog, … PrivateKeyEntry` : c'est la preuve que la copie et le mot de passe gardé vont
ensemble. Sinon, refais la clé maintenant, avant toute installation.

## 3. Fabriquer et signer (à chaque version)

```
cd ~/cooklog &&
git fetch &&
git checkout COMMIT &&
export ANDROID_HOME=~/android-sdk &&
./gradlew :core:test :pilote:assembleRelease :app:assembleRelease &&
bash outils/signer.sh ~/cle-cooklog/cooklog.p12
```

Remplace `COMMIT` par l'identifiant de 40 caractères donné avec le tutoriel. « HEAD detached » ou « HEAD est
maintenant sur… » est normal. N'utilise pas `git pull` ensuite.

Gradle signe d'abord avec la clé publique, puis `signer.sh` **remplace** cette signature par la tienne. Il
s'arrête si les deux applis n'ont pas la même clé ou si l'une garde la clé publique. Il doit finir par
« OK : interface et pilote signés avec la même clé privée ».

Note l'**empreinte** affichée : elle n'est pas secrète et doit rester la même à chaque version.

Interface de secours, plus lente (à faire aussi avant la première installation) :

```
./gradlew -Pprudent=true :pilote:assembleRelease :app:assembleRelease &&
bash outils/signer.sh ~/cle-cooklog/cooklog.p12
```

Les fichiers signés sont dans `apk/`, rapide et prudente, avec leur liste `SHA256SUMS`. Si la signature
échoue (mauvais mot de passe par exemple), les fichiers déjà signés restent en place. Installe-les avec `bash outils/installer.sh` (guide, étape 8).

## 4. Laisser GitHub fabriquer et signer

À la place de l'étape 3, GitHub peut tout faire. Il faut lui confier la clé une fois, depuis la machine qui l'a :

```
bash outils/cle_github.sh ~/cle-cooklog/cooklog.p12
```

Le script vérifie la clé et le mot de passe sur place, puis les range dans les secrets de l'environnement
`publication` du dépôt. GitHub les garde chiffrés, ne les montre plus, et ne les ouvre qu'à la branche `main`,
après ta validation. Termine toujours par **Revoke** sur https://github.com/settings/applications, ligne
« GitHub CLI » : sinon l'autorisation donnée au script reste ouverte.
Garde tes deux copies : on ne peut pas récupérer la clé depuis GitHub.

Ensuite, chaque fusion dans `main` qui change `versionName` publie une version (`.github/workflows/release.yml`) :

- les applis sont fabriquées dans une première étape, qui n'a pas accès à la clé ;
- la deuxième attend ta validation (page de l'exécution, **Review deployments**, **Approve and deploy**), puis
  les signe (`outils/signer_github.sh`) et compare l'empreinte à `outils/empreinte_cle.txt` ;
- secret absent, autre clé ou clé publique : tout s'arrête et rien n'est publié.

Sur le robot : **Réglages**, **Mises à jour**, **Rechercher une mise à jour**. Android refuse toute version
signée avec une autre clé. Depuis un ordinateur : `bash outils/telecharger.sh`, puis `bash outils/installer.sh`.

Ne valide que si tu viens de fusionner une version. Ta validation protège la clé, pas ton compte : active
la double authentification sur GitHub.

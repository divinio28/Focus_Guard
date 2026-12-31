# Downloads / Téléchargements

**Latest official version / Dernière version officielle : [0.1.0-beta.2](https://github.com/divinio28/Focus_Guard/releases/tag/v0.1.0-beta.2)**, a trial version / une version d'essai.

## English

Official APKs are published only on this repository's [Releases page](../../../releases). APK files are never stored in this folder.

A build is official only if it is published there **and** signed with our certificate. Debug builds and files attached to workflow runs are for testing.

### Requirements

Android 8.0 or later, on an `arm64-v8a`, `armeabi-v7a` or `x86_64` device. Nearly all Android phones qualify.

### Install

1. Download `focus-guard-v0.1.0-beta.2.apk` from [its release page](https://github.com/divinio28/Focus_Guard/releases/tag/v0.1.0-beta.2).
2. Open the file on your phone.
3. Allow your browser or file manager to install apps when Android asks. You can remove that permission afterwards.

This version installs next to earlier test builds and does not take over their data. Turn protection off in the test build first. To update, install the new version over the old one. If Android reports a conflicting signature, stop: one of the two files is not official.

### Check the file

```sh
sha256sum --check focus-guard-v0.1.0-beta.2.apk.sha256
apksigner verify --print-certs focus-guard-v0.1.0-beta.2.apk
```

The certificate's SHA-256 must match `signing-certificate.sha256` in this folder. `apksigner` prints it in lowercase and without colons.

## Français

Les APK officiels sont publiés uniquement sur la [page Releases](../../../releases) de ce dépôt. Aucun fichier APK n'est conservé dans ce dossier.

Une version n'est officielle que si elle est publiée à cet endroit **et** signée avec notre certificat. Les versions de débogage et les fichiers joints aux workflows servent aux tests.

### Configuration requise

Android 8.0 ou une version ultérieure, sur un appareil `arm64-v8a`, `armeabi-v7a` ou `x86_64`. C'est le cas de presque tous les téléphones Android.

### Installer

1. Téléchargez `focus-guard-v0.1.0-beta.2.apk` depuis [la page de cette version](https://github.com/divinio28/Focus_Guard/releases/tag/v0.1.0-beta.2).
2. Ouvrez le fichier sur votre téléphone.
3. Autorisez votre navigateur ou gestionnaire de fichiers à installer des applications quand Android le demande. Vous pourrez ensuite retirer cette autorisation.

Cette version s'installe à côté des versions d'essai précédentes, sans reprendre leurs données. Arrêtez d'abord la protection dans la version d'essai. Pour une mise à jour, installez la nouvelle version par-dessus l'ancienne. Si Android signale un conflit de signature, arrêtez-vous : l'un des deux fichiers n'est pas officiel.

### Vérifier le fichier

```sh
sha256sum --check focus-guard-v0.1.0-beta.2.apk.sha256
apksigner verify --print-certs focus-guard-v0.1.0-beta.2.apk
```

L'empreinte SHA-256 du certificat doit correspondre au fichier `signing-certificate.sha256` de ce dossier. `apksigner` l'affiche en minuscules et sans les deux-points.

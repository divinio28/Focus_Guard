# FOCUS GUARD

[English](README.md)

> Reprenez le contrôle. Une décision à la fois.

FOCUS GUARD est une application libre et gratuite qui vous aide à reprendre la main sur votre attention et vos habitudes numériques. Elle fonctionne hors ligne, sans compte, et vos données restent sur votre appareil.

Ce n'est pas un traitement médical et elle ne remplace pas un accompagnement professionnel.

## État du projet

**Il n'existe pas encore de version officielle.** L'application est en cours de test et n'est pas prête pour un usage quotidien.

| Fonctionnalité | État |
| --- | --- |
| Sessions de focus : choisir une durée, commencer, mettre en pause, reprendre, terminer | Écrit, calculé par le cœur Rust |
| Historique sur l'appareil, suppression, temps de focus du jour et des 7 derniers jours | Écrit |
| Objectif quotidien facultatif, sans série de jours | Écrit |
| Notification à la fin d'une session, même application fermée | Écrit |
| Courte présentation au premier lancement, français et anglais | Écrit |
| Filtrage de domaines, règles d'usage, habitudes | Logique Rust uniquement, non reliée à l'application |
| Blocage de sites ou d'applications, SOS | Pas commencé |

**Cette version ne bloque rien.**

### Limites

- Après un redémarrage, une session en cours revient en pause. Le temps écoulé depuis le dernier enregistrement, au plus une minute environ à l'écran, est perdu.
- Certains fabricants arrêtent les applications en arrière-plan, ce qui peut retarder ou empêcher la notification de fin.
- Sans autorisation d'envoyer des notifications, ou de programmer des alarmes exactes sur Android 12, la fin d'une session n'est pas annoncée, ou l'est en retard. L'application le signale.
- L'historique reste uniquement sur cet appareil : ni sauvegarde ni export, et désinstaller l'application l'efface.
- L'usage avec un lecteur d'écran n'a pas encore été vérifié.

Voir la [feuille de route](docs/roadmap/roadmap.md) (en anglais) pour la suite.

## Principes

- **Confidentielle.** Ni compte, ni publicité, ni télémétrie, ni accès à Internet. Les seules autorisations servent à l'alerte de fin de session.
- **Honnête.** L'application dit ce qu'elle ne sait pas faire. Aucun filtre n'arrête tout.
- **Bienveillante.** Elle encourage, sans jamais culpabiliser ni punir. Il n'y a pas de série de jours à perdre.
- **À vous.** Elle ne cherche jamais à vous empêcher de contrôler votre propre appareil.

## Autorisations

| Autorisation | Pourquoi |
| --- | --- |
| Notifications (Android 13 et plus) | Pour signaler la fin d'une session. Demandée à la première session ; l'application fonctionne sans |
| Alarmes exactes (Android 12 et plus) | Pour la signaler à l'heure. Accordée par Android ; sur Android 12, vous pouvez la retirer |

L'application ne demande pas l'accès à Internet. Détails dans [données et vie privée](docs/privacy/data.md) (en anglais).

## Compiler

Il vous faut Rust, le JDK 17, le SDK et le NDK Android, ainsi que `cargo-ndk`. Le [guide d'installation](docs/development/setup.md) (en anglais) précise les versions.

```sh
cargo test --workspace          # Cœur Rust
cd apps/android
./gradlew :app:assembleDebug    # Application Android
```

## Organisation du code

```text
Interface Compose → Kotlin → UniFFI → cœur Rust → Kotlin → interface Compose
```

| Chemin | Contenu |
| --- | --- |
| `crates/` | Cœur Rust, indépendant de toute plateforme |
| `platforms/android/engine/` | Adaptateur Kotlin autour du cœur Rust |
| `apps/android/` | Application Android |
| `docs/` | Architecture, vie privée, sécurité, développement et feuille de route |

Commencez par la [présentation de l'architecture](docs/architecture/overview.md) (en anglais).

## Contribuer

Les contributions sont les bienvenues en français et en anglais. Lisez d'abord [CONTRIBUTING.fr.md](CONTRIBUTING.fr.md). Pour un problème de sécurité, consultez [SECURITY.fr.md](SECURITY.fr.md).

## Licence

[GNU AGPL 3.0](LICENSE)

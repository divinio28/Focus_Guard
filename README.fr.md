# FOCUS GUARD

[English](README.md)

> Reprenez le contrôle. Une décision à la fois.

FOCUS GUARD est une application libre et gratuite qui vous aide à reprendre la main sur votre attention et vos habitudes numériques. Elle fonctionne hors ligne, sans compte, et vos données restent sur votre appareil.

Ce n'est pas un traitement médical et elle ne remplace pas un accompagnement professionnel.

## État du projet

Le projet en est à sa **première étape**. Il n'est pas encore prêt pour un usage quotidien.

| Fonctionnalité | État |
| --- | --- |
| Sessions de focus : choisir une durée, commencer, mettre en pause, reprendre, terminer | Écrit, calculé par le cœur Rust |
| Français et anglais, avec choix dans les réglages | Écrit |
| Filtrage de domaines, règles d'usage, habitudes, bilans | Logique Rust uniquement, non reliée à l'application |
| Blocage de sites ou d'applications, SOS, historique, notifications | Pas commencé |

**Cette version ne bloque rien.** Le projet Android doit encore passer sa première compilation complète avec le SDK Android. Voir la [feuille de route](docs/roadmap/roadmap.md) (en anglais) pour les détails.

## Principes

- **Confidentielle.** Ni compte, ni publicité, ni télémétrie. La version actuelle ne demande aucune autorisation Android.
- **Honnête.** L'application dit ce qu'elle ne sait pas faire. Aucun filtre n'arrête tout.
- **Bienveillante.** Elle encourage, sans jamais culpabiliser ni punir. Il n'y a pas de série de jours à perdre.
- **À vous.** Elle ne cherche jamais à vous empêcher de contrôler votre propre appareil.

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

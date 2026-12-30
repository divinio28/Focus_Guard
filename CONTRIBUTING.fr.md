# Contribuer à FOCUS GUARD

[English](CONTRIBUTING.md)

Merci pour votre aide. Les tickets, les pull requests et les relectures sont les bienvenus en français comme en anglais.

## Avant de commencer

- Pour tout changement plus important qu'une petite correction, ouvrez d'abord un ticket afin de convenir de l'approche.
- Préparez votre ordinateur avec le [guide d'installation](docs/development/setup.md) (en anglais).
- Lisez la [présentation de l'architecture](docs/architecture/overview.md) (en anglais) pour savoir où placer votre modification.

## Règles pour le code

- Les crates Rust restent indépendants de la plateforme. Ils ne lisent jamais l'horloge, n'utilisent pas les API Android et ne contiennent aucun texte destiné aux utilisateurs.
- L'interface n'affirme jamais ce que l'application ne fait pas. Une fonctionnalité absente est présentée comme indisponible, sans bouton inactif.
- Toute nouvelle dépendance ou autorisation Android doit être justifiée dans la pull request.
- Le code qui touche à la sécurité ou à la vie privée doit être testé.
- Préférez le code le plus simple qui fonctionne. N'ajoutez une abstraction que lorsqu'un deuxième usage l'exige.
- Aucun emoji nulle part : code, textes de l'application, notifications, documentation, commits, branches, tags, pull requests, tickets et notes de version. Utilisez des mots ou les icônes vectorielles de l'application. La CI vérifie les fichiers.

## Langues

Tout texte visible par les utilisateurs existe en français et en anglais, dans la même pull request. Si vous ne parlez qu'une des deux langues, dites-le : quelqu'un vous aidera pour l'autre. Le [guide de traduction](docs/development/translation.md) précise le ton et le vocabulaire.

`README`, `CONTRIBUTING` et `SECURITY` existent aussi dans les deux langues. Mettez les deux versions à jour en même temps. Si les utilisateurs remarqueront votre changement, ajoutez-le à `CHANGELOG.md` dans les deux langues.

## Avant d'ouvrir une pull request

```sh
cargo fmt --all --check
cargo clippy --workspace --all-targets --all-features -- -D warnings
cargo test --workspace
python3 scripts/check_i18n.py
python3 scripts/check_no_emoji.py
cd apps/android && ./gradlew :engine:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug
```

N'indiquez que les vérifications que vous avez réellement exécutées. Si l'une d'elles n'a pas pu tourner sur votre ordinateur, précisez laquelle.

## Licence des contributions

Les contributions sont publiées sous licence [GNU AGPL 3.0](LICENSE), comme le reste du projet.

# FOCUS GUARD

[English](README.md)

> Reprenez le contrôle. Une décision à la fois.

FOCUS GUARD est une application libre et gratuite qui vous aide à reprendre la main sur votre attention et vos habitudes numériques. Elle ne demande aucun compte, n'a aucun serveur, et vos données restent sur votre appareil.

Ce n'est pas un traitement médical et elle ne remplace pas un accompagnement professionnel.

<table>
<tr>
<td><img src="docs/images/fr/home.png" width="200" alt="Écran d'accueil avec une session en cours"></td>
<td><img src="docs/images/fr/session.png" width="200" alt="Une session de focus en cours"></td>
<td><img src="docs/images/fr/progress.png" width="200" alt="Progrès des 7 derniers jours"></td>
<td><img src="docs/images/fr/protection.png" width="200" alt="Protection active"></td>
</tr>
</table>

## Comment l'utiliser

Lancez une session depuis « Focus », suivez votre temps dans « Progrès » et activez « Protection » pour refuser les sites de votre liste. Le [guide d'utilisation](docs/guide-utilisation.fr.md) détaille chaque étape, en images.

## État du projet

**Il n'existe pas encore de version officielle.** L'application est en cours de test et n'est pas prête pour un usage quotidien.

| Fonctionnalité | État |
| --- | --- |
| Sessions de focus : choisir une durée, commencer, mettre en pause, reprendre, terminer | Écrit, calculé par le cœur Rust |
| Historique sur l'appareil, suppression, temps de focus du jour et des 7 derniers jours | Écrit |
| Objectif quotidien facultatif, sans série de jours | Écrit |
| Notification à la fin d'une session, même application fermée | Écrit |
| Courte présentation au premier lancement, français et anglais | Écrit |
| Blocage des sites de votre liste, avec exceptions, par un VPN local | Écrit, pas encore testé sur un vrai téléphone |
| Liste de sites pour adultes (désactivée par défaut) et import de votre liste | Écrit, pas encore testé sur un vrai téléphone |
| État de la protection vérifié, alerte quand elle s'arrête, diagnostic à copier | Écrit, pas encore testé sur un vrai téléphone |
| Engagements : bilan du jour, 7 et 30 jours, rappel facultatif, sans série | Écrit, pas encore testé sur un vrai téléphone |
| Rappels d'usage : temps par application, heures choisies, un rappel calme par jour | Écrit, pas encore testé sur un vrai téléphone |
| SOS : pause avec respiration guidée, messages, idées, notes facultatives gardées sur l'appareil | Écrit, pas encore testé sur un vrai téléphone |

**Aucun filtre de sites n'est complet.**

### Limites

- Après un redémarrage, une session en cours revient en pause. Le temps écoulé depuis le dernier enregistrement, au plus une minute environ à l'écran, est perdu.
- Certains fabricants arrêtent les applications en arrière-plan, ce qui peut retarder ou empêcher la notification de fin.
- Sans autorisation d'envoyer des notifications, ou de programmer des alarmes exactes sur Android 12, la fin d'une session n'est pas annoncée, ou l'est en retard. L'application le signale.
- L'historique reste uniquement sur cet appareil : ni sauvegarde ni export, et désinstaller l'application l'efface.
- Le blocage de sites refuse seulement leurs adresses. Une application ou un navigateur avec son propre DNS chiffré, une adresse déjà connue (un site visité juste avant d'être bloqué, par exemple) ou un autre VPN le contournent.
- L'usage avec un lecteur d'écran n'a pas encore été vérifié.

Voir la [feuille de route](docs/roadmap/roadmap.md) (en anglais) pour la suite.

## Principes

- **Confidentielle.** Ni compte, ni publicité, ni télémétrie, ni serveur à nous. Rien de ce que vous consultez n'est journalisé.
- **Honnête.** L'application dit ce qu'elle ne sait pas faire. Aucun filtre n'arrête tout.
- **Bienveillante.** Elle encourage, sans jamais culpabiliser ni punir. Il n'y a pas de série de jours à perdre.
- **À vous.** Elle ne cherche jamais à vous empêcher de contrôler votre propre appareil.

## Autorisations

| Autorisation | Pourquoi |
| --- | --- |
| Notifications (Android 13 et plus) | Pour signaler la fin d'une session, ou l'arrêt de la protection. Demandée à la première session ou activation ; l'application fonctionne sans |
| Alarmes exactes (Android 12 et plus) | Pour la signaler à l'heure. Accordée par Android ; sur Android 12, vous pouvez la retirer |
| Accès aux données d'utilisation, donné dans les réglages d'Android | Rappels d'usage seulement, si vous les activez : le temps passé dans les applications choisies |
| Internet et état du réseau | Protection seulement : transmettre les demandes d'adresses que vous n'avez pas bloquées aux serveurs DNS habituels de votre réseau |
| Lancement au démarrage | Seulement pour reprendre la protection laissée active, et mettre en pause une session en cours |
| Service au premier plan | Garder le filtre en marche, avec une notification visible |
| VPN, demandé par Android quand vous activez la protection | Voir les demandes d'adresses de sites, dans le téléphone |

Détails dans [données et vie privée](docs/privacy/data.md) (en anglais).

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

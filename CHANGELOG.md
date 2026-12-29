# Changelog / Journal des modifications

Versions follow [Semantic Versioning](https://semver.org). Each version lists its changes in English and French.

Les versions suivent la [gestion sémantique de version](https://semver.org/lang/fr/). Chaque version présente ses changements en anglais et en français.

## [Unreleased]

### English

- Protection: block the sites you list, with exceptions, through a local VPN that only handles requests for site addresses. No server of ours, and nothing is logged.
- Protection says it is active only after checking that a witness site is refused. It warns you, once, when it stops: another VPN, a failure, strict private DNS, or “Block connections without VPN”.
- An adult-site list, shipped with the app and off by default, and the import of your own list from a file, without network.
- Protection comes back after a restart when Android allows it, and says so when it can't. Help for the optional always-on VPN.
- A diagnosis you can copy, without any site or app name.
- Cut chosen apps off the Internet, during focus sessions or until you stop (Android 10 and later). The phone, messages, emergencies, settings and FOCUS GUARD are never cut. If the relay fails, the Internet comes back and you are told.
- The app now asks for internet access, to pass the lookups you haven't blocked to your network's usual DNS servers.

### Français

- Protection : bloquer les sites de votre liste, avec des exceptions, grâce à un VPN local qui ne traite que les demandes d'adresses de sites. Aucun serveur à nous, et rien n'est journalisé.
- La protection ne s'annonce active qu'après avoir vérifié qu'un site témoin est refusé. Elle vous prévient, une fois, quand elle s'arrête : autre VPN, panne, DNS privé strict ou « Bloquer les connexions sans VPN ».
- Une liste de sites pour adultes, livrée avec l'application et désactivée par défaut, et l'import de votre propre liste depuis un fichier, sans réseau.
- La protection reprend après un redémarrage quand Android le permet, et le dit sinon. Aide pour le VPN permanent, facultatif.
- Un diagnostic que vous pouvez copier, sans aucun nom de site ni d'application.
- Couper d'Internet les applications choisies, pendant les sessions de focus ou jusqu'à l'arrêt (Android 10 et plus). Le téléphone, les messages, les urgences, les réglages et FOCUS GUARD ne sont jamais coupés. Si le relais tombe en panne, Internet revient et vous êtes prévenu.
- L'application demande désormais l'accès à Internet, pour transmettre aux serveurs DNS habituels de votre réseau les demandes que vous n'avez pas bloquées.

### English

- History of your sessions, kept on this device. Delete one session or all of them.
- Today's focus time, the last 7 days, and an optional daily goal.
- A notification when a session ends, even with the screen off or the app closed.
- A session survives closing the app, and comes back paused after a restart.
- A short introduction on first launch.
- The selected tab and the secondary buttons are easier to see.

### Français

- Historique de vos sessions, conservé sur cet appareil. Supprimez-en une ou toutes.
- Temps de focus du jour, des 7 derniers jours, et un objectif quotidien facultatif.
- Une notification à la fin d'une session, même écran éteint ou application fermée.
- La session survit à la fermeture de l'application, et revient en pause après un redémarrage.
- Une courte présentation au premier lancement.
- L'onglet actif et les boutons secondaires sont plus visibles.

## [0.1.0-beta.1] - 2026-12-29

### English

- Focus sessions: choose a duration, start, pause, resume and end.
- French and English, following the device language or your choice in the settings.

### Français

- Sessions de focus : choisir une durée, commencer, mettre en pause, reprendre et terminer.
- Français et anglais, selon la langue de l'appareil ou votre choix dans les réglages.

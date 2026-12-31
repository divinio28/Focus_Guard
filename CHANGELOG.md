# Changelog / Journal des modifications

Versions follow [Semantic Versioning](https://semver.org). Each version lists its changes in English and French.

Les versions suivent la [gestion sémantique de version](https://semver.org/lang/fr/). Chaque version présente ses changements en anglais et en français.

## [Unreleased]

## [0.1.0-beta.2] - 2026-12-31

### English

- First public version. It is a trial version: keep an eye on it and report what goes wrong.
- Protection no longer loses sight of the network: one empty answer from Android could leave the filter with no DNS server, stuck on “Checking”. The list of networks is read again until one is found and when the app opens; if Android has a network and the filter still has no server, protection pauses, says so and gives the Internet back. The diagnosis shows how many networks Android sees and when the list was last updated.
- No more “couldn't be checked” warning while the network is missing or does not answer: protection says it is waiting for a network, and checks again once it answers.
- Commitments: note each day as kept or as a hard moment, change it at any time, see the last 7 and 30 days, with no streak to lose. An optional, calm daily reminder.
- SOS, always on the home screen: a guided breathing pause that starts in one tap, supportive messages, ideas of things to do, a way to start again after a hard moment without blame, and optional notes that stay on the device and can be erased. Without internet; still when Android's animations are off. It is not medical care.
- Protection: block the sites you list, with exceptions, through a local VPN that only handles requests for site addresses. No server of ours, and nothing is logged.
- Protection says it is active only after checking that a witness site is refused. It warns you, once, when it stops: another VPN, a failure, strict private DNS, or “Block connections without VPN”.
- An adult-site list, shipped with the app and off by default, and the import of your own list from a file, without network.
- Protection comes back after a restart when Android allows it, and says so when it can't. Help for the optional always-on VPN.
- A diagnosis you can copy, without any site or app name.
- On a slow or unstable network, lookups wait longer and are sent again, and protection says it is waiting for a network.
- If the filter stops answering, or the DNS servers go silent to it while the network works, protection pauses to give the Internet back, says so once, and tries again a few times. A network cut of a couple of minutes can trigger this pause; protection comes back by itself.
- The app now asks for internet access, to pass the lookups you haven't blocked to your network's usual DNS servers.
- History of your sessions, kept on this device. Delete one session or all of them.
- Today's focus time, the last 7 days, and an optional daily goal.
- A notification when a session ends, even with the screen off or the app closed.
- A session survives closing the app, and comes back paused after a restart.
- A short introduction on first launch.
- The selected tab and the secondary buttons are easier to see.
- Known limit: tried on very few phones. Battery use, how long protection holds and use with TalkBack are not measured yet.
- Known limit: site blocking only refuses addresses of sites. An app or browser with its own encrypted DNS, an address already known or another VPN gets around it.
- Known limit: an exception for an address starting with “www.” allows the whole site.
- Known limit: some manufacturers stop apps in the background. After a phone restart, the daily reminder comes back the next time the app is opened.
- Known limit: after a network cut of about two minutes, protection often pauses (26 of 34 test runs on emulators) and comes back by itself; until then, listed sites are not blocked.
- Known limit: there is no backup. Uninstalling erases the history, the commitments, the notes and the lists.
- Known limit: this official app installs next to earlier test builds; their data is not carried over, and only one of the two can protect at a time.

### Français

- Première version publique. C'est une version d'essai : gardez un œil dessus et signalez ce qui ne va pas.
- La protection ne perd plus le réseau de vue : une seule réponse vide d'Android pouvait laisser le filtre sans aucun serveur DNS, bloqué sur « Vérification ». La liste des réseaux est relue tant qu'aucun n'est trouvé et à l'ouverture de l'application ; si Android a un réseau et que le filtre n'a toujours aucun serveur, la protection se met en pause, le dit et rend Internet. Le diagnostic montre le nombre de réseaux vus par Android et l'heure de la dernière mise à jour.
- Plus d’alerte « impossible de vérifier » quand le réseau manque ou ne répond pas : la protection indique qu’elle attend un réseau, puis vérifie à nouveau dès qu’il répond.
- Engagements : notez chaque jour « tenu » ou « moment difficile », modifiez-le quand vous voulez, suivez les 7 et 30 derniers jours, sans série à perdre. Un rappel quotidien calme, facultatif.
- SOS, toujours sur l'accueil : une pause avec respiration guidée qui démarre en un geste, des messages de soutien, des idées d'activités, de quoi recommencer après un moment difficile sans reproche, et des notes facultatives qui restent sur l'appareil et s'effacent. Sans Internet ; immobile quand les animations d'Android sont désactivées. Ce n'est pas un soin médical.
- Protection : bloquer les sites de votre liste, avec des exceptions, grâce à un VPN local qui ne traite que les demandes d'adresses de sites. Aucun serveur à nous, et rien n'est journalisé.
- La protection ne s'annonce active qu'après avoir vérifié qu'un site témoin est refusé. Elle vous prévient, une fois, quand elle s'arrête : autre VPN, panne, DNS privé strict ou « Bloquer les connexions sans VPN ».
- Une liste de sites pour adultes, livrée avec l'application et désactivée par défaut, et l'import de votre propre liste depuis un fichier, sans réseau.
- La protection reprend après un redémarrage quand Android le permet, et le dit sinon. Aide pour le VPN permanent, facultatif.
- Un diagnostic que vous pouvez copier, sans aucun nom de site ni d'application.
- Sur un réseau lent ou instable, les recherches attendent plus longtemps et sont renvoyées, et la protection dit qu'elle attend un réseau.
- Si le filtre ne répond plus, ou si les serveurs DNS se taisent pour lui alors que le réseau marche, la protection se met en pause pour rendre Internet, le dit une seule fois, et réessaie quelques fois. Une coupure du réseau d'environ deux minutes peut déclencher cette pause ; la protection revient d'elle-même.
- L'application demande désormais l'accès à Internet, pour transmettre aux serveurs DNS habituels de votre réseau les demandes que vous n'avez pas bloquées.
- Historique de vos sessions, conservé sur cet appareil. Supprimez-en une ou toutes.
- Temps de focus du jour, des 7 derniers jours, et un objectif quotidien facultatif.
- Une notification à la fin d'une session, même écran éteint ou application fermée.
- La session survit à la fermeture de l'application, et revient en pause après un redémarrage.
- Une courte présentation au premier lancement.
- L'onglet actif et les boutons secondaires sont plus visibles.
- Limite connue : essayée sur très peu de téléphones. La batterie, la tenue de la protection dans la durée et l'usage avec TalkBack ne sont pas encore mesurés.
- Limite connue : le blocage ne refuse que des adresses de sites. Une application ou un navigateur avec son propre DNS chiffré, une adresse déjà connue ou un autre VPN le contourne.
- Limite connue : une exception pour une adresse commençant par « www. » autorise le site entier.
- Limite connue : certains fabricants arrêtent les applications en arrière-plan. Après un redémarrage du téléphone, le rappel quotidien revient à la prochaine ouverture de l'application.
- Limite connue : après une coupure réseau d’environ deux minutes, la protection se met souvent en pause (26 essais sur 34 sur émulateur) puis reprend d’elle-même ; en attendant, les sites listés ne sont pas bloqués.
- Limite connue : il n'y a pas de sauvegarde. Désinstaller efface l'historique, les engagements, les notes et les listes.
- Limite connue : cette application officielle s'installe à côté des versions d'essai précédentes ; leurs données ne sont pas reprises, et une seule des deux peut protéger à la fois.

## [0.1.0-beta.1] - 2026-12-29

### English

- Focus sessions: choose a duration, start, pause, resume and end.
- French and English, following the device language or your choice in the settings.

### Français

- Sessions de focus : choisir une durée, commencer, mettre en pause, reprendre et terminer.
- Français et anglais, selon la langue de l'appareil ou votre choix dans les réglages.

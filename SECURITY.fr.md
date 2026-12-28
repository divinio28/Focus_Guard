# Politique de sécurité

[English](SECURITY.md)

## Signaler une vulnérabilité

N'ouvrez pas de ticket public. Sur le dépôt GitHub, allez dans **Security**, puis **Report a vulnerability**. Seuls les mainteneurs peuvent voir le signalement. Vous pouvez écrire en français ou en anglais.

Décrivez ce qu'une personne malveillante pourrait faire, les étapes pour le reproduire et la version concernée. N'incluez aucune donnée personnelle.

## Versions prises en charge

Il n'existe pas encore de version publique. Les corrections sont apportées au code le plus récent.

## Ce qui constitue une vulnérabilité

- Des données qui quittent l'appareil ou deviennent lisibles par une autre application.
- L'application indique que la protection est active alors qu'elle ne l'est pas.
- Une valeur stockée ou reçue qui fait planter l'application ou corrompt des données.
- Une autorisation utilisée à d'autres fins que celles annoncées.

## Ce qui n'en est pas une

FOCUS GUARD ne cherche pas à résister à la personne qui possède l'appareil. Pouvoir désactiver la protection, désinstaller l'application ou effacer ses données est voulu. Un site absent d'une liste de blocage relève d'un ticket ordinaire, pas d'une vulnérabilité.

Le [modèle de menace](docs/security/threat-model.md) (en anglais) explique ces choix.

# Translation guide

French and English have equal status. Write each text naturally in its own language instead of translating word for word.

## Tone

- Encourage. Never blame, scare or count failures.
- Say plainly what the app doesn't do.
- French uses *vous*. Avoid forms that depend on the reader's gender, such as *prêt·e*, by rewording the sentence.

| Avoid | Prefer |
| --- | --- |
| You failed your session. | Every minute counts. |
| Vous avez échoué. | Chaque minute compte. |

## Vocabulary

| English | Français |
| --- | --- |
| Focus (the section) | Focus |
| focus session | session de focus |
| to focus | se concentrer |
| protection | protection |
| progress | progrès (navigation), suivi (feature) |
| settings | réglages |
| setback | moment difficile |
| device | appareil |
| permission | autorisation |
| blocklist, allowlist | liste de blocage, liste d'autorisation |

## Rules

- Never write user-facing text in Kotlin or Rust.
- Use plurals for counted things. French needs `one`, `many` and `other`.
- Format dates and numbers with the locale from `LocalConfiguration`.
- In French, put `\u00A0` before `?`, `!`, `:` and `;` so that lines don't break there.
- Accessibility labels are translated like any other text.

Run `python3 scripts/check_i18n.py` before opening a pull request.

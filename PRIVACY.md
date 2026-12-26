# Privacy Policy / Politique de confidentialité — Satsu

_Last updated: 2026-12-26_

## English

Satsu is a local-first comic, manga, and webtoon reader. We do not host, bundle, or sell books or chapters.

### Data stored on your device
- Your library, reading history, bookmarks, preferences, downloads, and any JSON source packs or servers you configure remain on your device unless you enable Cloud Sync.
- When you browse or read from an external source or self-hosted server you configure, network requests go directly from your device to that endpoint under its own privacy policy.

### Optional Cloud Sync (Satsu Pro)
- Cloudflare D1 stores the sign-in provider (`provider`), its account ID (`subject`), your Satsu user ID, optional verified `email` and account creation date. Each device has a sync ID (`device_id`), a `platform` and a last sync time.
- The latest snapshot (`payload`) includes library titles, source IDs, series, cover and chapter URLs, favorites, categories, bookmarks, history, reading duration and page progress. We store its version, update time, sending device, encryption flag and ETag. An optional passphrase encrypts the snapshot on your device with AES-256-GCM. Identity and device records remain separate.
- Records remain while the account is active. We purge unsubscribed accounts after 12 months of inactivity. Confirm deletion in **More → Data & Storage → Cloud Sync → Delete cloud data** for immediate deletion, or visit <https://getsatsu.app/delete-account> and email support@getsatsu.app. We delete your records within 7 days of verifying an email request. Local sign-out leaves cloud data intact.

### Advertising & consent (non-FOSS builds)
- Free store builds may display ads served by **Google AdMob** on safe Library and Browse surfaces and between paged chapters (never inside continuous scrolling or WebView verification).
- Where required (EEA/France, UK, Switzerland), **Google User Messaging Platform (UMP)** asks for consent before initializing ads. Change choices anytime via **Settings → About → Privacy options**.
- Ads are disabled for Satsu Pro members.

### Subscriptions (non-FOSS builds)
- Optional memberships are processed by **Google Play** via **RevenueCat** (purchase receipts and app user ID, linked to your verified provider and account ID for sync, without card details).

### Opt-in crash reporting (non-FOSS builds)
- When enabled in Settings and configured with a Sentry DSN, technical crash traces (with PII disabled) are sent to **Sentry**.

### Contact
- Support: `support@getsatsu.app` · Web: <https://getsatsu.app/privacy>

---

## Français

Satsu est un lecteur local de mangas, bandes dessinées et webtoons. Nous n’hébergeons ni ne vendons aucun livre ou chapitre.

- **Données locales** : bibliothèque, historique, signets, réglages, téléchargements et packs JSON restent sur votre appareil sauf activation de la synchronisation cloud.
- **Synchronisation cloud (Satsu Pro)**. Cloudflare D1 conserve le fournisseur de connexion (`provider`), votre identifiant chez lui (`subject`), votre identifiant Satsu, votre adresse vérifiée facultative (`email`) et la date de création du compte. Nous enregistrons aussi l’identifiant de synchronisation (`device_id`), la plateforme (`platform`) et la dernière synchronisation de chaque appareil.
- Le dernier instantané (`payload`) contient les titres, identifiants des sources, URL des séries, couvertures et chapitres, favoris, catégories, signets, historique, temps de lecture et progression. Nous conservons aussi la version, la date de mise à jour, l’appareil émetteur, l’état du chiffrement et l’ETag. Une phrase secrète facultative chiffre l’instantané sur l’appareil avec AES-256-GCM. Les données du compte et des appareils restent séparées.
- Nous conservons ces données tant que le compte est actif. Les comptes sans abonnement sont supprimés après 12 mois d’inactivité. Confirmez la suppression dans **Plus → Données et stockage → Synchronisation cloud → Supprimer les données cloud** pour une suppression immédiate ou consultez <https://getsatsu.app/delete-account> et écrivez à support@getsatsu.app. La suppression intervient dans les 7 jours après vérification de la demande par e-mail. La déconnexion locale conserve les données cloud.
- **Publicité et consentement** : Google AdMob sur les écrans sûrs des versions gratuites (hors FOSS), avec consentement Google UMP en France/EEE, au Royaume-Uni et en Suisse.
- **Abonnements** : Google Play via RevenueCat (reçu d’achat et identifiant lié au fournisseur et au compte vérifiés pour la synchronisation).
- **Rapports de plantage** : optionnels via Sentry (sans données personnelles).

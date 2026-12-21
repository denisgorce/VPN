# Bouclier

Application Android qui bloque pubs, traqueurs et domaines malveillants pour **toutes les applis**, via un **VPN local sans serveur**.

## Fonctionnement

- Bouclier crée un VPN qui ne reçoit **que les requêtes DNS** (traduction d'un nom de site en adresse IP).
- Domaine présent dans une liste : réponse « domaine inexistant » (NXDOMAIN), la pub ou le traqueur ne se charge pas.
- Autres requêtes : relayées en **DNS over HTTPS** (port 443, chiffré) vers Cloudflare `1.1.1.1` (défaut), Google `8.8.8.8` ou Quad9 `9.9.9.9`. Secours automatique sur le DNS du réseau (port 53) si HTTPS échoue.
- Le reste du trafic ne passe pas par l'appli : pas de ralentissement, pas de serveur à héberger, aucune donnée envoyée à un tiers.

## Fonctions

| Écran | Rôle |
|---|---|
| Accueil | Activer / désactiver, compteurs (requêtes analysées, bloquées, %) |
| Journal | 300 dernières requêtes (en mémoire seulement), appui sur un domaine : autoriser / bloquer / copier |
| Mes domaines bloqués | Blocages perso, sous-domaines compris |
| Mes exceptions | Domaines jamais bloqués (la règle la plus précise l'emporte) |
| Listes et DNS | Choix des listes, liste supplémentaire (URL https), mise à jour, serveur DNS |
| Notification | Nombre de requêtes bloquées + bouton « Désactiver » |

Listes proposées : liste de base intégrée (≈ 65 domaines, hors ligne), HaGeZi Light (par défaut), HaGeZi Normal, HaGeZi Pro, StevenBlack, AdAway. Mise à jour automatique hebdomadaire (désactivable).

## Build

L'APK est généré par **GitHub Actions** à chaque push sur `main` (ou manuellement : *Actions > Build APK > Run workflow*) :

- artefact `Bouclier-apk` dans l'exécution du workflow
- release GitHub `v1.0.N` avec l'APK en pièce jointe (téléchargeable depuis le téléphone)

Stack : Java, AGP 8.2.2, Gradle 8.4, minSdk 24 (Android 7.0), targetSdk 34, aucune dépendance externe.

### Signature

Sans configuration, l'APK release est signé avec une clé de debug générée par le runner : il s'installe, mais une nouvelle version peut exiger de désinstaller la précédente.

Pour des mises à jour sans désinstallation, ajouter ces **secrets** dans *Settings > Secrets and variables > Actions* :

| Secret | Contenu |
|---|---|
| `KEYSTORE_BASE64` | keystore encodé en base64 |
| `KEYSTORE_PASSWORD` | mot de passe du keystore |
| `KEY_ALIAS` | alias de la clé (facultatif : à défaut, première clé du fichier) |
| `KEY_PASSWORD` | mot de passe de la clé (facultatif s'il est identique) |

Secret absent ou invalide : le build ne s'arrête pas, il signe avec la clé de debug et l'indique dans le résumé du build. Ne jamais committer le keystore ni ses mots de passe.

## Réglages Android conseillés

- **DNS privé** (Paramètres > Réseau et Internet) : « Automatique » ou « Désactivé ». Un nom d'hôte personnalisé contourne le filtre.
- **Démarrage automatique** : Réglages VPN > Bouclier > roue dentée > « VPN permanent ». Ne pas cocher « Bloquer les connexions sans VPN » (Bouclier ne fait passer que le DNS).
- **Navigateur** : laisser le DNS sécurisé (Chrome) ou le DNS via HTTPS (Firefox) désactivé ou par défaut.

## Android Auto

Option « Compatibilité Android Auto » (cochée par défaut, écran Listes et DNS) : Android Auto, Google Play services (liaison avec la voiture), Maps et Waze passent hors VPN. Sans elle, la connexion à la voiture peut échouer. Changement appliqué à chaud, sans couper le filtre plus d'une seconde.

Option « Pause automatique pendant Android Auto » (cochée par défaut) : Android Auto refuse de démarrer s'il détecte un VPN. Bouclier lit l'état de connexion publié par Android Auto (fournisseur `androidx.car.app.connection`), ferme le tunnel tant que la voiture est connectée et le rouvre seul ensuite. La notification affiche « Bouclier en pause ».

## Limites

- Un seul VPN actif à la fois sur Android : en activer un autre coupe Bouclier.
- Pubs servies par le même domaine que le contenu (YouTube, Facebook, Instagram) : non bloquables par DNS.
- Requêtes DNS en TCP (réponses très volumineuses, rares) non relayées.

## Structure

| Fichier | Rôle |
|---|---|
| `FilterVpnService.java` | VPN local, boucle de lecture, réponse NXDOMAIN ou relais DNS, notification |
| `DnsPacket.java` | Lecture IPv4/UDP/DNS, fabrication des réponses (sommes de contrôle) |
| `Blocklist.java` | Listes en mémoire (tableaux triés) + règles perso |
| `Domains.java` | Normalisation, lecture des formats de liste, priorité des règles |
| `ListUpdater.java` | Téléchargement, fusion, cache hors ligne, mise à jour hebdomadaire |
| `Sources.java` | Définition des listes proposées |
| `Upstream.java` | Choix du résolveur (DoH ou DNS du réseau) |
| `Doh.java` | Client DNS over HTTPS (RFC 8484, port 443) |
| `MainActivity`, `LogActivity`, `RulesActivity`, `ListsActivity` | Écrans |
| `assets/base.txt` | Liste de base intégrée |

Listes tierces : [HaGeZi](https://github.com/hagezi/dns-blocklists), [StevenBlack](https://github.com/StevenBlack/hosts), [AdAway](https://github.com/AdAway/adaway.github.io), chacune sous sa propre licence.

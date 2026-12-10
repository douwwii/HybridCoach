# Passerelle HybridCoach

La passerelle relie le dialogue Android aux API OpenAI et Anthropic. Elle ne stocke ni les messages ni les données sportives. Déployer une instance par profil utilisateur. Le jeton privé de l’instance autorise les appels et la facturation associée.

## Démarrer

1. Installer Python 3.10 ou plus récent et conserver l’arborescence du dépôt. Le serveur lit les instructions du coach depuis les assets Android.
2. Configurer les variables suivantes dans le gestionnaire de secrets du service. Le jeton de passerelle peut être généré avec `python3 -c 'import secrets; print(secrets.token_urlsafe(32))'`. Fixer les modèles à des identifiants accessibles pour les comptes API concernés.
3. Démarrer `python3 coach-gateway/server.py`. Le serveur écoute sur `127.0.0.1:8787` par défaut. Exposer ce port via un proxy HTTPS avec un certificat reconnu par Android. Désactiver les journaux de corps de requête et de query string au niveau du proxy, en particulier sur le retour OAuth. Configurer un délai supérieur à 115 secondes et limiter les requêtes à 400 000 octets.
4. Sur Android, ouvrir **Mon coach → Discuter avec le coach IA**. Saisir l’origine HTTPS, le jeton et le fournisseur. Les clés des API restent côté serveur. Les jetons de connexion mobile sont conservés en mémoire pour la durée du processus.

| Variable | Rôle |
| --- | --- |
| `HYBRIDCOACH_GATEWAY_TOKEN` | Jeton d’accès privé de 24 caractères ou plus |
| `HYBRIDCOACH_GATEWAY_PORT` | Port local facultatif |
| `OPENAI_API_KEY`, `OPENAI_MODEL` | Compte API OpenAI et modèle pour le choix **OpenAI API** |
| `ANTHROPIC_API_KEY`, `ANTHROPIC_MODEL` | Compte API Anthropic et modèle pour le choix **Claude API**. Le modèle sert aussi à **Claude Console**. |

## Associer Claude Console

Le choix **Claude Console** utilise la facturation liée d’Anthropic. Enregistrer une application OAuth, inscrire le compte de test, configurer la fédération et précréer le profil client côté opérateur. L’attestation client et le jeton opérateur sont distincts et doivent être renouvelés par l’infrastructure qui déploie la passerelle. Fournir à l’instance les chemins vers leurs fichiers, lisibles uniquement par le processus de service. Configurer des quotas sur le compte opérateur et les comptes API.

| Variable | Rôle |
| --- | --- |
| `CLAUDE_LINK_CLIENT_ID` | Identifiant de l’application OAuth enregistrée |
| `CLAUDE_LINK_PROFILE_ID` | Identifiant du profil client précréé dans l’organisation opératrice |
| `CLAUDE_LINK_REDIRECT` | URL HTTPS enregistrée se terminant par `/claude/billing/callback` |
| `CLAUDE_CLIENT_ASSERTION_FILE` | Fichier contenant l’assertion client signée, lue à chaque échange |
| `CLAUDE_OPERATOR_TOKEN_FILE` | Fichier contenant le jeton fédéré de l’opérateur, lu à chaque appel facturé |
| `CLAUDE_LINK_RECORD` | Chemin du fichier d’association sur un volume privé persistant. Valeur par défaut `.local/claude-link.json`. |

Dans le dialogue Android, choisir **Claude Console**, toucher **Associer Claude Console**, autoriser l’organisation dans le navigateur, puis revenir à l’app et toucher **Vérifier la liaison**. **Désactiver sur cette passerelle** bloque les nouveaux appels locaux. Révoquer l’autorisation côté Anthropic depuis la console pour mettre fin à la liaison distante. [Configurer la facturation liée](https://platform.claude.com/docs/en/manage-claude/oauth-apps/linked-billing/set-up-your-app) · [Liaison et facturation](https://platform.claude.com/docs/en/manage-claude/oauth-apps/linked-billing/link-and-bill-a-customer)

Pour utiliser le forfait ChatGPT, choisir **Continuer avec ChatGPT** dans l’application. Ce flux ouvre le navigateur et appelle OpenAI depuis Android avec l’autorisation du compte. Il dépend des conditions d’accès à *Sign in with ChatGPT*. [Connexion et éligibilité](https://developers.openai.com/siwc/quickstart)

Tests locaux avec réponses fournisseurs simulées. Lancer `PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s coach-gateway -v` depuis la racine.

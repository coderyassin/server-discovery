# 🔐 Runbook DevOps : Configuration TLS/SSL & Déploiement du Cluster Eureka

Ce document décrit la procédure standardisée pour générer les certificats PKCS12, configurer la chaîne de confiance (`truststore`) et déployer les nœuds du service de découverte **Eureka** en HTTPS sur Ubuntu 24.04 via `systemd`.

## 📋 Prérequis

* **Système :** Ubuntu 24.04 LTS
* **Java :** OpenJDK 25 (`/usr/lib/jvm/java-25-openjdk-amd64`)
* **Droits :** Accès `sudo` pour la création du répertoire `/etc/ssl/discovery` et la gestion `systemd`
* **Variables à adapter par nœud :**
  * `NODE_IP` : Adresse IP du nœud courant (ex. `192.168.11.110`)
  * `NODE_ALIAS` : Identifiant unique du nœud dans le truststore (ex. `discovery-node-1`)
  * `SPRING_PROFILE` : Profil Spring correspondant (`peer1`, `peer2`, `peer3`)

> ⚠️ **Sécurité DevOps :** Les mots de passe ci-dessous (`Am9Le9hc7ikuollem9Nissay`, `ChangeMeTrust123`) sont donnés à titre d'exemple pour l'environnement de staging/pré-prod. En production, injectez-les via un gestionnaire de secrets ou un fichier `.env` protégé (`chmod 600`) et ne les commitez jamais dans Git.

---

## 🛠️ Étape 1 : Préparation du répertoire et génération du Keystore

Chaque nœud Eureka doit posséder son propre `keystore` contenant sa clé privée et son certificat incluant son adresse IP dans les **SAN** (*Subject Alternative Names*).

```bash
# 1. Créer le répertoire et attribuer les droits à l'utilisateur applicatif (ex: yascode)
sudo mkdir -p /etc/ssl/discovery
sudo chown -R yascode:yascode /etc/ssl/discovery

# 2. Générer la paire de clés et le certificat auto-signé (validité 365 jours)
/usr/lib/jvm/java-25-openjdk-amd64/bin/keytool -genkeypair \
  -alias server-discovery \
  -keyalg RSA \
  -keysize 2048 \
  -storetype PKCS12 \
  -keystore /etc/ssl/discovery/discovery-keystore.p12 \
  -storepass Am9Le9hc7ikuollem9Nissay \
  -keypass Am9Le9hc7ikuollem9Nissay \
  -dname "CN=discovery-service, OU=DevOps, O=Yascode, L=Casablanca, ST=Casablanca-Settat, C=MA" \
  -validity 365 \
  -ext "SAN=DNS:peer1,DNS:peer2,DNS:peer3,IP:192.168.11.110,IP:127.0.0.1"

# 3. Restreindre l'accès à la clé privée
chmod 600 /etc/ssl/discovery/discovery-keystore.p12
```

---

## 📤 Étape 2 : Exportation du certificat public

Pour permettre aux autres nœuds Eureka (réplication) et aux microservices clients de faire confiance à ce serveur sans erreur `PKIX path building failed`, il faut extraire sa clé publique.

```bash
/usr/lib/jvm/java-25-openjdk-amd64/bin/keytool -exportcert \
  -alias server-discovery \
  -keystore /etc/ssl/discovery/discovery-keystore.p12 \
  -storetype PKCS12 \
  -storepass Am9Le9hc7ikuollem9Nissay \
  -file /tmp/discovery-server-node1.crt
```

---

## 🤝 Étape 3 : Construction du Truststore partagé

Le `client-truststore.p12` doit contenir les certificats publics des **3 nœuds Eureka**. Il sera distribué sur tous les nœuds du cluster ainsi que sur tous les microservices clients.

```bash
# Importer le certificat du Nœud 1 (répéter avec discovery-node-2 et discovery-node-3)
/usr/lib/jvm/java-25-openjdk-amd64/bin/keytool -importcert \
  -alias discovery-node-1 \
  -file /tmp/discovery-server-node1.crt \
  -keystore /etc/ssl/discovery/client-truststore.p12 \
  -storetype PKCS12 \
  -storepass ChangeMeTrust123 \
  -noprompt

# Nettoyer le fichier temporaire et sécuriser le truststore
rm -f /tmp/discovery-server-node1.crt
chmod 644 /etc/ssl/discovery/client-truststore.p12
```

### Vérification du contenu du Truststore

```bash
/usr/lib/jvm/java-25-openjdk-amd64/bin/keytool -list \
  -keystore /etc/ssl/discovery/client-truststore.p12 \
  -storetype PKCS12 \
  -storepass ChangeMeTrust123
```

---

## ⚙️ Étape 4 : Configuration de l'environnement et du service Systemd

### 1. Créer le fichier des variables d'environnement (`/etc/ssl/discovery/discovery.env`)

Créez ce fichier sur chaque nœud en adaptant `SPRING_PROFILE`, `EUREKA_HOSTNAME` et les URLs des peers :

```bash
cat << 'EOF' > /etc/ssl/discovery/discovery.env
SERVER_PORT=8761
SPRING_PROFILE=peer1
EUREKA_HOSTNAME=192.168.11.110

# Keystore & Truststore
TLS_KEYSTORE=/etc/ssl/discovery/discovery-keystore.p12
TLS_KEYSTORE_PASSWORD=Am9Le9hc7ikuollem9Nissay
TLS_TRUSTSTORE=/etc/ssl/discovery/client-truststore.p12
TLS_TRUSTSTORE_PASSWORD=ChangeMeTrust123

# Authentification Basic Auth & Peers
EUREKA_USER=admin
EUREKA_PASSWORD=SecretEurekaPassword
EUREKA_PEERS_URL=https://admin:SecretEurekaPassword@192.168.11.111:8761/eureka/,https://admin:SecretEurekaPassword@192.168.11.112:8761/eureka/
EOF

# Sécuriser le fichier contenant les mots de passe
chmod 600 /etc/ssl/discovery/discovery.env
```

### 2. Installer et activer le service `systemd`

Copiez le fichier `infra/systemd/discovery-service.service` dans `/etc/systemd/system/discovery-service.service`, puis exécutez :

```bash
sudo systemctl daemon-reload
sudo systemctl enable discovery-service
sudo systemctl start discovery-service
```

### 3. Commandes d'exploitation courantes

* **Vérifier le statut :** `sudo systemctl status discovery-service`
* **Suivre les logs en temps réel :** `sudo journalctl -u discovery-service -f`
* **Redémarrer après mise à jour du `.jar` :** `sudo systemctl restart discovery-service`

---

## ✅ Checklist de validation post-déploiement

* [ ] **Statut Systemd :** `systemctl is-active discovery-service` retourne `active`.
* [ ] **Healthcheck Actuator :** `curl -k https://192.168.11.110:8762/actuator/health` retourne `{"status":"UP"}`.
* [ ] **Logs de réplication :** Aucune erreur `SSLHandshakeException` ou `401 Unauthorized` dans `journalctl -u discovery-service`.
* [ ] **Dashboard Eureka :** Sur `https://192.168.11.110:8761`, les autres nœuds apparaissent bien dans la section **DS Replicas**.
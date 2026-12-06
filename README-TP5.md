# TP5 Spring Cloud : Configuration centralisée de la « Calculatrice » avec Spring Cloud Config

- **Matière** : Architecture MicroServices (MPSRCC1), Faculté des Sciences de Sfax
- **Auteur** : Chtourou Nour & Damak Ameni
- **Versions** : Spring Boot 4.0.9, Spring Cloud 2025.1.5

## Livrables

- Projet `calculatrice-spring-cloud` : pom racine et 5 modules (`eureka-service`, `config-service`, `calcul-service`, `historique-service`, `gateway-service`).
- Dépôt de configuration `calculatrice-config-repo`, fourni sous forme d'archive `.zip` incluant `.git`.
- Dépôt de configuration situé dans `C:\Architecture micro-services\TP5-MS\calculatrice-config-repo`. Le chemin contient un espace : dans `config-service`, il est écrit `file:///C:/Architecture%20micro-services/TP5-MS/calculatrice-config-repo`.

**Ports** : eureka-service 8761, config-service 9999, gateway-service 8888, calcul-service 8081 (profil dev) et 8083 (profil prod), historique-service 8082 (profil dev).

---

## Partie B : Dépôt Git de configuration

Sept fichiers de propriétés (`application.properties`, `calcul-service[-dev|-prod].properties`, `historique-service[-dev|-prod].properties`) et un `.gitignore` (qui exclut `.idea/`).

Sortie de `git --no-pager log --oneline` :

```
ab7e6c4 (HEAD -> master) Test E.3 : deuxieme message
9b00716 Test E.3 : message modifie
89f2672 Limite d'historique-service abaissee a 2, nom d'equipe modifie
46ad67e Limite de calcul-service relevee a 2000
49952bb Configuration initiale de la calculatrice
```

Les commits correspondent à B.2 (`49952bb`), E.1 (`46ad67e`) et E.3 (`89f2672`, puis deux commits de test pour la question E.3).

**Question B.1.** Les deux instances reçoivent la même ligne `eureka.instance.instance-id=${spring.application.name}:${server.port}`. Le serveur ne remplace pas les `${...}` : chaque microservice les résout localement. Elles déclarent donc `calcul-service:8081` et `calcul-service:8083`. `spring.application.name` vient du `application.properties` local, et `server.port` du fichier local (8081) ou de la ligne de commande `--server.port=8083` (priorité 1). Le tableau de bord Eureka affiche bien ces deux identifiants.

---

## Partie C : Serveur de configuration `config-service`

Module Spring Boot avec les dépendances Config Server, Eureka Discovery Client et Actuator, annoté `@EnableConfigServer`, port 9999.

### C.5 : API REST du serveur (préfixe `http://localhost:9999`)

| N° | Requête | Statut | Résultat observé |
|---|---|---|---|
| 1 | `/calcul-service/default` | 200 | 2 sources (`calcul-service.properties`, `application.properties`), `calcul.max-operande` = 1000 |
| 2 | `/calcul-service/dev` | 200 | 3 sources, `calcul-service-dev.properties` en tête (100), `profiles` = `["dev"]` |
| 3 | `/calcul-service/prod` | 200 | `calcul-service-prod.properties` en tête (1000000) |
| 4 | `/historique-service/dev` | 200 | `historique-service-dev.properties` en tête (`max-operations` = 3), puis `historique-service.properties` (50), puis `application.properties` |
| 5 | `/application/default` | 200 | Une seule source : `application.properties` |
| 6 | `/inconnu-service/default` | 200 | Même réponse que la 5, pas d'erreur 404 |
| 7 | `/calcul-service-dev.properties` | 200 | Texte brut, propriétés fusionnées, `calcul.max-operande: 100` |
| 8 | `/calcul-service/default/master` | 200 | Identique à la 1, avec `"label":"master"` |

La valeur `version` de chaque réponse est l'identifiant du commit servi (`49952bb7...` au moment des tests).

![Requête 2 : /calcul-service/dev](captures/capture1-config-dev.png)

**Question C.1.** Le client retient **100**, la valeur de `calcul-service-dev.properties`. Le serveur renvoie les sources de la plus spécifique à la plus générale, et le client s'arrête à la première définition. C'est la priorité 2 du tableau A.2 (dépôt, fichier « service + profil »), qui l'emporte sur la priorité 3 (fichier « service » seul).

**Question C.2.** Avantage : un nouveau service reçoit les propriétés communes sans fichier dédié. Inconvénient : si `spring.application.name` est mal orthographié (par exemple `calcul-servce`), le serveur répond 200 avec les seules propriétés communes, sans erreur. Le microservice démarre sans ses propriétés propres, et l'échec survient plus tard (`Could not resolve placeholder`), ou silencieusement avec des valeurs par défaut. Une faute de nom est donc difficile à détecter.

---

## Partie D : Les clients `calcul-service` et `historique-service`

Ajouts : dépendances `spring-cloud-starter-config` et `spring-boot-starter-actuator`, `spring.config.import=optional:configserver:http://localhost:9999`, suppression des réglages `eureka.instance.*`, `registry-fetch-interval-seconds`, `loadbalancer.cache.ttl` et `forward-headers-strategy` des fichiers locaux (désormais reçus du dépôt). Lecture de la configuration par `@Value` dans un bean `@RefreshScope` (`ConfigController`, `CalculController`) dans `calcul-service`, et par `@ConfigurationProperties` (`HistoriqueParams`) dans `historique-service`.

### D.4 : calcul-service (instance 8081, profil default)

| N° | Requête | Statut | Résultat observé |
|---|---|---|---|
| 1 | `GET /calcul/config` | 200 | `service` calcul-service, `port` 8081, `profil` default, `maxOperande` 1000, message « Configuration par defaut (profil default) », `equipe` « Equipe Calculatrice - FSS » |
| 2 | `GET /calcul/somme?a=2&b=3` | 200 | `5` |
| 3 | `GET /calcul/somme?a=5000&b=1` | 400 | `Erreur : operande hors limite (max 1000)` |
| 4 | `GET /calcul/produit?a=1000&b=1000` | 200 | `1000000` (la limite est inclusive) |
| 5 | `GET /actuator/env/calcul.max-operande` | 200 | valeur 1000, source `configserver:...calcul-service.properties` |
| 6 | `GET /actuator/env/eureka.instance.prefer-ip-address` | 200 | valeur `true`, source `configserver:...application.properties` |

Seconde instance (port 8083, `--server.port=8083`) : `GET /calcul/config` renvoie 200 avec la même configuration, `port` 8083.

**Question D.1.** Pour `server.port` et pour `spring.application.name`, la source n'est pas le serveur de configuration : c'est le fichier `application.properties` local de `calcul-service` (8081 et `calcul-service`), ou la ligne de commande pour le port de l'instance 8083.

**Question D.2.** Résultats de l'expérience, avec `config-service` arrêté :
- L'instance 8083 déjà démarrée continue de calculer (`GET /calcul/somme?a=2&b=3` renvoie `5`).
- Relance de l'instance 8081 **avec `optional:`** : le client tente plusieurs fois de joindre le serveur (`Fetching config from server at : http://localhost:9999`, puis `Exception on Url` et `Could not locate PropertySource`), mais ces échecs ne sont que des avertissements et le démarrage continue. L'erreur fatale arrive tard, à la création d'un bean : `PlaceholderResolutionException: Could not resolve placeholder 'calcul.max-operande'`.
- Relance **sans `optional:`** : l'échec est immédiat, dans `ConfigServerConfigDataLoader`, avant la création des beans et avant Tomcat : `Caused by: java.net.ConnectException: Connection refused`.

Le second message est plus clair : il désigne la vraie cause, un serveur de configuration injoignable. Le premier parle d'une propriété manquante et masque la cause. Conclusion : un microservice dépend de son serveur de configuration **au démarrage** (pas ensuite), et `optional:` repousse l'échec sans le supprimer.

### D.5 : historique-service (port 8082, profil default)

| N° | Requête | Statut | Résultat observé |
|---|---|---|---|
| 1 | `GET /operations/config` | 200 | `maxOperations` 50, `profil` default, message « Configuration par defaut (profil default) », `equipe` « Equipe Calculatrice - FSS » |
| 2 | `POST /operations` `{"operateur":"somme","a":8,"b":2}` | 201 | `{"id":1,"operateur":"somme","a":8,"b":2,"resultat":10}` |
| 3 | `POST /operations` `{"operateur":"produit","a":5000,"b":2}` | 400 | `{"erreur":"Erreur : operande hors limite (max 1000)"}` |
| 4 | `POST /operations` `{"operateur":"division","a":7,"b":0}` | 400 | `{"erreur":"Erreur : division par 0 impossible"}` |
| 5 | `GET /operations` | 200 | Tableau avec la seule opération 1 |

La requête 3 montre qu'une propriété du dépôt (`calcul.max-operande`) agit sur toute la chaîne `historique-service` → OpenFeign → `calcul-service`, sans qu'`historique-service` la connaisse.

![POST produit 5000x2 : 400](captures/capture2-historique-400.png)

### D.6 : à travers la passerelle (préfixe `http://localhost:8888`)

| N° | Requête | Statut | Résultat observé |
|---|---|---|---|
| 1 | `GET /calcul-service/calcul/config` (plusieurs fois) | 200 | `port` alterne entre 8081 et 8083, `maxOperande` 1000 |
| 2 | `GET /historique-service/operations/config` | 200 | Même réponse que D.5, requête 1 |
| 3 | `GET /config-service/calcul-service/default` | 200 | La réponse de C.5, requête 1 : la route dynamique transmet la requête au serveur de configuration |
| 4 | `GET /actuator/gateway/routes` | 200 | 4 routes : CALCUL-SERVICE, GATEWAY-SERVICE, HISTORIQUE-SERVICE, CONFIG-SERVICE |

![Tableau de bord Eureka](captures/capture3-eureka.png)

**Question D.3.** Deux moyens d'empêcher n'importe quel client de la passerelle de lire la configuration :
1. **Ne pas exposer `config-service` par la passerelle** : exclure ce service des routes dynamiques et le laisser accessible seulement sur le réseau interne, et protéger son API par une authentification (Spring Security).
2. **Chiffrer les valeurs sensibles** avec Spring Cloud Config : le dépôt contient `{cipher}...` au lieu du secret en clair, et le serveur ne le déchiffre qu'au moment de le servir.

---

## Partie E : Modifier la configuration sans redémarrer

### E.1 : modification du dépôt (commit `46ad67e`, `calcul.max-operande=2000`)

| N° | Requête | Statut | Résultat observé |
|---|---|---|---|
| 1 | `GET :9999/calcul-service/default` | 200 | `calcul.max-operande` = 2000, `version` = `46ad67e6e6a4e...` (nouveau commit) |
| 2 | `GET :8081/calcul/config` | 200 | `maxOperande` toujours 1000 : le microservice n'a pas été prévenu |
| 3 | `GET :8081/calcul/somme?a=1500&b=1` | 400 | `Erreur : operande hors limite (max 1000)` |

### E.2 : `POST /actuator/refresh`

| Requête | Statut | Résultat observé |
|---|---|---|
| `POST :8081/actuator/refresh` | 200 | `["config.client.version","calcul.message","calcul.max-operande"]` |
| `GET :8081/calcul/config` (après) | 200 | `maxOperande` = 2000, message « Limite relevee a 2000 (modification E.1) » |
| `GET :8081/calcul/somme?a=1500&b=1` | 200 | `1501` |
| `GET :8083/calcul/somme?a=1500&b=1` (instance non rafraîchie) | 400 | `Erreur : operande hors limite (max 1000)` |
| `POST :8083/actuator/refresh` | 200 | mêmes clés |
| `GET :8083/calcul/somme?a=1500&b=1` | 200 | `1501` |

Chaque instance doit être rafraîchie séparément.

![POST /actuator/refresh puis GET /calcul/config](captures/capture4-refresh.png)

**Question E.1.** Le serveur de configuration n'a rien à recharger car il ne garde rien en mémoire : il relit le dépôt à chaque requête, et il est donc toujours à jour (en E.1, sa réponse montrait 2000 dès le commit). C'est le **client** qui a figé la valeur dans son environnement au démarrage ; le refresh lui fait redemander la configuration.

### E.3 : `@ConfigurationProperties` contre `@Value`

Dépôt modifié (commit `89f2672`) : `historique.max-operations=2`, message modifié, et `calculatrice.equipe` modifiée.

| N° | Requête | Statut | Résultat observé |
|---|---|---|---|
| 0 | `POST :8082/actuator/refresh` | 200 | `["config.client.version","historique.max-operations","historique.message","calculatrice.equipe"]` |
| 1 | `GET /operations/config` | 200 | `maxOperations` = 2, nouveau message, mais `equipe` = « Equipe Calculatrice - FSS » (ancienne valeur) |
| 2 | `POST /operations` somme 1+1 | 201 | opération `id` 2 |
| 3 | `POST /operations` somme 2+2 | 409 | `{"erreur":"Historique plein : 2 operations au maximum"}` |
| 4 | `DELETE /operations/1` | 204 | opération 1 supprimée |
| 5 | `POST /operations` somme 2+2 | 201 | acceptée (`id` 3) |

Rafraîchissement de `calcul-service` : `POST /actuator/refresh` sur 8081 puis 8083 renvoie `["config.client.version","calculatrice.equipe"]` ; `GET /calcul/config` affiche ensuite `equipe` = « Equipe Calculatrice - FSS (modification E.3) » sur les deux instances, car `ConfigController` est en `@RefreshScope`.

**Question E.2.**

| Élément | Après un refresh |
|---|---|
| `@Value` dans un bean `@RefreshScope` | relu : le bean est détruit puis recréé (`equipe` mise à jour dans `calcul-service`) |
| `@Value` dans un bean ordinaire | non relu : `equipe` est restée l'ancienne dans `historique-service` |
| Attribut d'un bean `@ConfigurationProperties` | re-lié automatiquement par les setters (`maxOperations` est passé à 2) |

Règle de conception : pour une configuration modifiable à chaud, on utilise un bean `@ConfigurationProperties` (avec setters, donc pas un `record`) ou un bean `@RefreshScope`, et on évite les `@Value` dans des beans ordinaires.

**Question E.3.** Expérience sur `calcul.message` :

| Étape | `calcul.message` sur 9999 | `version` | Refresh sur 8081 | `message` sur 8081 |
|---|---|---|---|---|
| Modification sans commit | nouvelle valeur (« Deuxieme test sans commit ») | `9b00716c...` (ancien commit) | `["calcul.message"]` | nouvelle valeur |
| Après le commit | inchangé | `ab7e6c4a...` (nouveau commit) | `[]` | inchangé |

Avec un dépôt local `file:///`, le serveur lit directement les fichiers du dossier, sans clonage : il voit les modifications non validées. Le commit ne conditionne donc pas la lecture, mais il donne une **version** traçable (qui a changé quoi, quand) et permet le retour arrière (`git revert`). Un serveur qui clonerait un dépôt distant (`https://`) ne se comporterait pas de la même façon : il ne verrait que ce qui est commité **et poussé**, donc une modification locale non validée n'aurait aucun effet (fonctionnement décrit dans le TP, non testé ici).

---

## Partie F : Profils dev et prod

### F.1 : instance 8081 en profil dev

La console affiche `The following 1 profile is active: "dev"` puis `Located environment: name=calcul-service, profiles=[dev]`.

| N° | Requête | Statut | Résultat observé |
|---|---|---|---|
| 1 | `GET /calcul/config` | 200 | `profil` dev, `maxOperande` 100, message « Profil dev : operandes limites a 100 » |
| 2 | `GET /calcul/somme?a=150&b=1` | 400 | `Erreur : operande hors limite (max 100)` |
| 3 | `GET /calcul/somme?a=99&b=1` | 200 | `100` |
| 4 | `GET /actuator/env/calcul.max-operande` | 200 | `activeProfiles` = `["dev"]`, valeur 100 de `calcul-service-dev.properties` ; la valeur 2000 de `calcul-service.properties` est masquée |

### F.2 : instance 8083 en profil prod (`--server.port=8083 --spring.profiles.active=prod`)

| Requête | Statut | Résultat observé |
|---|---|---|
| `GET :8083/calcul/config` | 200 | `profil` prod, `maxOperande` 1000000, message « Profil prod : operandes limites a 1 000 000 » |
| `GET :8888/calcul-service/calcul/config` (plusieurs fois) | 200 | alternance : 8081 / dev / 100, puis 8083 / prod / 1000000 |
| `GET :8888/calcul-service/calcul/somme?a=500&b=1` (6 fois) | 400 / 200 | alternance de `Erreur : operande hors limite (max 100)` et de `501` |

![Alternance dev/prod via la passerelle](captures/capture5-passerelle-dev-prod.png)

La dernière requête illustre ce qu'il ne faut pas faire : deux instances d'un même service derrière un répartiteur de charge doivent avoir la même configuration, sinon le client obtient des réponses différentes pour la même requête. Les profils servent à distinguer des environnements, pas des instances d'un même environnement.

### F.3 : historique-service en profil dev

| N° | Requête | Statut | Résultat observé |
|---|---|---|---|
| 1 | `GET /operations/config` | 200 | `profil` dev, `maxOperations` 3, message « Profil dev : 3 operations au maximum » |
| 2 à 4 | `POST /operations` somme 1+1 (3 fois) | 201 | opérations 1, 2 et 3 créées |
| 5 | `POST /operations` somme 1+1 | 409 | `{"erreur":"Historique plein : 3 operations au maximum"}` |
| 6 | `GET :9999/historique-service/dev` | 200 | `max-operations` = 3 (`-dev`), puis 2 (`historique-service.properties`, valeur de E.3) ; `version` = `89f2672...` |

![Consoles : Located environment avec les profils](captures/capture6-consoles-profils.png)

**Question F.1.** `calculatrice.equipe` et les réglages `eureka.instance.*` viennent de `application.properties` du dépôt, servi à tous les services quel que soit le profil (priorité 4 du tableau A.2). Il ne fallait donc pas les recopier dans `calcul-service-prod.properties` : ce serait dupliquer la configuration, ce que la configuration centralisée cherche à éviter.

**Question F.2.** Il faut créer dans le dépôt le fichier `application-prod.properties` avec la ligne :
`eureka.instance.lease-renewal-interval-in-seconds=30`
Ce fichier est servi uniquement aux services lancés en profil `prod`, et il l'emporte sur `application.properties` ; les autres profils gardent 5 s. Il faut aussi y ajouter `eureka.instance.lease-expiration-duration-in-seconds=90` (valeur par défaut) : avec une expiration à 10 s et un battement toutes les 30 s, Eureka retirerait l'instance entre deux battements.

---

## Questions de partie A

**A.4-1.** `historique-service` ne peut pas obtenir l'adresse du serveur de configuration auprès de l'annuaire, car la configuration est lue tout au début du démarrage, avant la création du client Eureka. Les réglages Eureka eux-mêmes viennent du serveur de configuration : il faut donc joindre ce serveur avant de pouvoir configurer l'annuaire. Son adresse ne peut pas dépendre de l'annuaire.

**A.4-2.** Les calculs continuent : la configuration est reçue une seule fois au démarrage et reste en mémoire (vérifié : `GET :8083/calcul/somme?a=2&b=3` renvoie `5` pendant la panne). En revanche, relancer `calcul-service` pendant la panne échoue : avec `optional:`, tard (`Could not resolve placeholder`), et sans `optional:`, immédiatement (`Connection refused`). Voir D.2.

**A.4-3.** Après un refresh de la seule instance 8081, la passerelle répartit les requêtes entre les deux instances : l'une renvoie la nouvelle valeur et l'autre l'ancienne. C'est une **incohérence** : une même requête donne des réponses différentes selon l'instance choisie (observé en E.2 : `somme?a=1500&b=1` donnait `1501` sur 8081 et `400` sur 8083). Il faut rafraîchir toutes les instances.

---

## Questions de synthèse

**1. Tableau A.3 : étape où la différence a été observée.**

| Aspect | TP4 | TP5 | Étape observée |
|---|---|---|---|
| Nombre de programmes | cinq | six, plus un dépôt Git | B.2 (dépôt), C.5 et D.6 (Eureka avec 4 services) |
| Dépendances Maven | Eureka, OpenFeign, Gateway, springdoc, Lombok | + config-server, + config client et actuator | C.2, D.1, D.5 |
| Emplacement des propriétés | `application.properties` dans le `.jar` | dépôt Git, fichier local réduit | C.5, D.2 |
| Réglages communs | recopiés dans 3 fichiers | écrits une fois dans `application.properties` du dépôt | D.4, requête 6 (source `configserver`) |
| Changer une valeur | modifier, recompiler, redéployer, redémarrer | modifier, commit, `POST /actuator/refresh` | E.1, E.2 |
| Environnements | aucune distinction | profils dev et prod | F.1, F.2, F.3 |
| Historique des modifications | aucun | `git log`, `version` dans la réponse | B.2, C.5, E.1 |
| Lecture d'une propriété en Java | `@Value` | `@Value` + `@RefreshScope`, `@ConfigurationProperties` | D.3, D.5, E.3 |
| Points Actuator | passerelle seulement | aussi `calcul-service` et `historique-service` | D.4 (requêtes 5 et 6), E.2 |
| Ordre de lancement | annuaire d'abord | annuaire, serveur de configuration, puis les autres | D.2 (le démarrage échoue sans le serveur) |

**2. Trajet du démarrage d'`historique-service` en profil dev.**
1. Lecture du `application.properties` local : nom `historique-service`, port 8082, `spring.config.import`, adresse de l'annuaire, Actuator.
2. Requête HTTP vers `config-service` : `GET http://localhost:9999/historique-service/default`, puis `GET .../historique-service/dev` (la console affiche deux `Located environment`, d'abord `profiles=[default]`, puis `profiles=[dev]`).
3. `config-service` lit dans le dépôt Git, dans l'ordre : `historique-service-dev.properties`, `historique-service.properties`, `application.properties`.
4. Environnement obtenu : `historique.max-operations` = **3** (valeur du fichier `-dev`, qui masque la valeur 2 de `historique-service.properties`).
5. Inscription dans Eureka avec l'identifiant `historique-service:8082` (construit à partir du `instance-id` du dépôt), puis démarrage de Tomcat sur le port 8082.

**3. Trois propriétés qui restent dans le fichier local.**
- `spring.application.name` : c'est le `{nom}` que le microservice envoie au serveur pour demander sa configuration.
- `spring.config.import` : c'est l'adresse du serveur de configuration, qu'il faut connaître avant de pouvoir lui parler.
- `server.port` : deux instances du même service ont le même nom mais des ports différents ; la ligne de commande suffit pour la seconde.

**4. `optional:`.**
Avantage : le microservice démarre même si le serveur de configuration est injoignable (utile en développement). Inconvénient : l'échec est masqué puis tardif, avec un message trompeur (`Could not resolve placeholder`), et le service risque de démarrer avec une configuration incomplète. En production, je choisirais **sans `optional:`** (échec immédiat et clair), avec un serveur de configuration redondant.

**5. Spring Cloud Bus.**
Il introduit un **bus de messages** (broker, par exemple RabbitMQ ou Kafka) auquel tous les microservices sont connectés. Le point Actuator `/actuator/busrefresh` remplace alors `/actuator/refresh` : un seul appel sur une instance diffuse l'ordre de rechargement à toutes les instances via le broker.

**6. `@Value` + `@RefreshScope` contre `@ConfigurationProperties`.**

| Critère | `@Value` + `@RefreshScope` | `@ConfigurationProperties` |
|---|---|---|
| Écriture | une annotation par propriété | une classe regroupe toutes les propriétés d'un préfixe |
| Conversion de types | automatique | automatique (relaxed binding : tirets vers camelCase) |
| Au refresh | le bean est détruit et recréé | les setters sont rappelés sur le même objet |
| Préférable | peu de propriétés isolées | groupe de propriétés liées, plusieurs propriétés à documenter |

Sans `@RefreshScope`, un `@Value` garde sa valeur de démarrage.

**7. Chiffrement des valeurs.**
Les valeurs sensibles sont stockées dans le dépôt avec le préfixe `{cipher}`, et produites ou vérifiées avec les points `/encrypt` et `/decrypt` du serveur. La clé est détenue par le **serveur de configuration** (clé symétrique ou keystore). Par défaut, c'est le serveur qui déchiffre la valeur, au moment où il répond à la requête du client ; le dépôt ne contient donc que le texte chiffré, et il faut protéger le transport (TLS) et l'accès au serveur.

**8. Rendre `gateway-service` client du serveur.**
- Ajouter la dépendance `spring-cloud-starter-config` dans son `pom.xml`.
- Dans son `application.yml`, garder `spring.application.name: gateway-service` et ajouter `spring.config.import: optional:configserver:http://localhost:9999`.
- Créer dans le dépôt le fichier `gateway-service.properties` (et un fichier par profil si besoin) avec les réglages à centraliser.
Gain : réglages de la passerelle (Eureka, délais, routes) centralisés, versionnés et modifiables sans recompiler. L'annuaire pourrait l'être aussi techniquement, mais il faudrait lancer le serveur de configuration avant lui, ce qui inverse l'ordre de lancement ; l'intérêt est faible, car l'annuaire est un composant d'infrastructure avec très peu de configuration.

**9. Revenir à la configuration précédente.**
Dans le dépôt de configuration, `git revert <commit>` crée un nouveau commit qui annule la modification malheureuse. Côté microservices, il faut alors **un `POST /actuator/refresh` par instance concernée** (sans recompilation ni redémarrage) ; `version` et `config.client.version` indiquent le nouveau commit servi. Au total : une opération Git, plus N refresh pour N instances.

**10. Mode `native`.**
On perd l'historique et la traçabilité (qui a modifié quoi, quand), le retour arrière par `git revert`, les branches et labels (une configuration par branche), l'identifiant de version dans les réponses, et la revue des modifications (pull request). Le mode `native` est suffisant pour du développement local, un test ou une maquette, sans besoin d'audit.

**11. Construire et lancer sans IntelliJ.**
À la racine de `calculatrice-spring-cloud`, une seule commande construit les cinq modules :
`mvn clean package -DskipTests`
Puis, dans six terminaux, dans cet ordre :
1. `java -jar eureka-service/target/eureka-service-0.0.1-SNAPSHOT.jar`
2. `java -jar config-service/target/config-service-0.0.1-SNAPSHOT.jar`
3. `java -jar calcul-service/target/calcul-service-0.0.1-SNAPSHOT.jar --spring.profiles.active=dev`
4. `java -jar calcul-service/target/calcul-service-0.0.1-SNAPSHOT.jar --server.port=8083 --spring.profiles.active=prod`
5. `java -jar historique-service/target/historique-service-0.0.1-SNAPSHOT.jar --spring.profiles.active=dev`
6. `java -jar gateway-service/target/gateway-service-0.0.1-SNAPSHOT.jar`
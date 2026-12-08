<div align="center">

# TP6 : gRPC et Protocol Buffers

### Microservices « Calculatrice »

![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.0.9-6DB33F?logo=springboot&logoColor=white)
![Spring Cloud](https://img.shields.io/badge/Spring%20Cloud-2025.1.4-6DB33F?logo=spring&logoColor=white)
![Spring gRPC](https://img.shields.io/badge/Spring%20gRPC-1.0.3-6DB33F)
![gRPC](https://img.shields.io/badge/gRPC%20Java-1.77.1-244C5A?logo=grpc&logoColor=white)
![Protobuf](https://img.shields.io/badge/Protobuf-4.33.4-4285F4)

**Architecture MicroServices (MPSRCC1) · Faculté des Sciences de Sfax**

**Travail en binôme : Ameni Damak et Nour Chtourou**

</div>

> Ce TP remplace l'appel HTTP interne `historique-service` → `calcul-service` (OpenFeign, TP4) par un appel **gRPC** décrit par un contrat **Protocol Buffers**. L'API REST vue par le client ne change pas. Le README du TP5 est conservé dans `README-TP5.md`.

## Sommaire

1. [Vue d'ensemble](#vue-densemble)
2. [Livrables](#livrables)
3. [Partie A : Questions de conception](#partie-a--questions-de-conception-a4)
4. [Partie B : Le contrat `calcul.proto`](#partie-b--le-contrat-calculproto)
5. [Partie C : calcul-service, serveur gRPC](#partie-c--calcul-service-devient-un-serveur-grpc)
6. [Partie D : historique-service, client gRPC](#partie-d--historique-service-appelle-calcul-service-en-grpc)
7. [Partie E : passerelle et dépôt de configuration](#partie-e--passerelle-et-dépôt-de-configuration)
8. [Questions de synthèse](#questions-de-synthèse)
9. [Annexes](#annexe--sortie-des-tests)

---

## Vue d'ensemble

```mermaid
flowchart LR
    C(["Client<br/>Swagger UI · Postman"]) -->|"HTTP / JSON"| G["gateway-service<br/>8888"]
    G -->|"HTTP · lb://"| H["historique-service<br/>8082"]
    H -->|"gRPC · Protobuf · HTTP/2"| A["calcul-service n°1<br/>REST 8081 · gRPC 9091"]
    H -->|"gRPC · Protobuf · HTTP/2"| B["calcul-service n°2<br/>REST 8083 · gRPC 9093"]
    E[("eureka-service<br/>8761")] -. "annuaire + métadonnée grpc.port" .- H
    K["config-service<br/>9999"] -. "configuration Git" .- A
    K -.- B
    K -.- H
```

| Service | Port(s) | Rôle |
|---|---|---|
| `eureka-service` | 8761 | Annuaire des services (publie aussi `grpc.port`) |
| `config-service` | 9999 | Configuration centralisée (dépôt Git) |
| `gateway-service` | 8888 | Passerelle HTTP (inchangée) |
| `calcul-service` n°1 | REST 8081 · **gRPC 9091** | Calculatrice, serveur gRPC |
| `calcul-service` n°2 | REST 8083 · **gRPC 9093** | Seconde instance |
| `historique-service` | 8082 | Historique des opérations, client gRPC |

**Résultats en un coup d'œil**

| Vérification | Résultat |
|---|---|
| Compilation Maven avec génération Protobuf | `BUILD SUCCESS` |
| Sept requêtes gRPC de C.5 (grpcurl) | 7 sur 7 conformes à l'énoncé |
| Huit requêtes de D.4 via `historique-service` | Statuts et réponses conformes |
| Répartition des appels entre les deux instances | Alternance 8081 / 8083 visible dans les traces |
| Passerelle (E.1) | Aucun changement pour le client |
| Changement de la limite par `POST /actuator/refresh` (E.2) | Appliqué sans redémarrage, puis remise à 2000 |

## Livrables

- Projet `calculatrice-spring-cloud` : pom racine et 5 modules. `calcul-service` et `historique-service` contiennent chacun `src/main/proto/calcul.proto` et un `pom.xml` modifié (le dossier `target/`, donc le code généré, n'est pas versionné).
- Archive `calculatrice-config-repo.zip` : dépôt de configuration avec son dossier `.git`, contenant les commits du TP6.
- Captures dans `captures/tp6/`.


Sortie de `git --no-pager log --oneline` dans `calculatrice-config-repo` :

```
db682c7 Limite de calcul-service remise a 2000
2b276c0 Limite de calcul-service abaissee a 500
de7924e Port gRPC de calcul-service publie dans Eureka
06b412c TP6 : retour a la configuration par defaut
ab7e6c4 Test E.3 : deuxieme message
9b00716 Test E.3 : message modifie
89f2672 Limite d'historique-service abaissee a 2, nom d'equipe modifie
46ad67e Limite de calcul-service relevee a 2000
49952bb Configuration initiale de la calculatrice
```

Le premier commit du TP6 remet la configuration par défaut (`historique.max-operations=50`, message par défaut). Le second (C.3) publie le port gRPC dans Eureka : `eureka.instance.metadata-map.grpc.port=${spring.grpc.server.port}`. Les deux derniers commits de la partie E.2 abaissent puis remettent la limite à 2000.

---

## Partie A : Questions de conception (A.4)

1. **Quel fichier joue le rôle de contrat ?** Le fichier `calcul.proto`. Une incohérence est détectée à la **compilation** : si le code utilise une méthode ou un champ absent du contrat, les classes générées par `protoc` ne contiennent pas ce nom et `mvn compile` échoue. Au TP4, une faute dans `@GetMapping("/calcul/{operateur}")` n'apparaissait qu'à l'**exécution** (erreur 404).
2. **Comment historique-service connaît-il le port gRPC ?** Chaque instance publie la métadonnée `grpc.port` dans Eureka (`eureka.instance.metadata-map.grpc.port=${spring.grpc.server.port}`), et `CalculGrpcClient` la lit avec `instance.getMetadata()`. Si on l'oubliait, le client prendrait la valeur de repli 9090 (défaut de Spring gRPC) : rien n'y écoute, l'appel échouerait en `UNAVAILABLE` et `OperationController` répondrait 503.
3. **Un client REST est-il affecté ?** Non : l'API REST reste sur 8081 et 8083, gRPC est un deuxième port. C'est un avantage des microservices : le protocole interne peut évoluer sans que les clients extérieurs (Swagger, passerelle) s'en aperçoivent.
4. **Le port gRPC peut-il être dans le dépôt Git ?** Non : sa valeur est différente pour chaque instance (comme `server.port`), alors que le dépôt est commun à toutes ; il reste donc dans le fichier local. La ligne qui publie ce port dans l'annuaire, elle, est identique pour toutes les instances (`${spring.grpc.server.port}` est résolu par chacune) : elle va dans le dépôt (voir C.3).

---

## Partie B : Le contrat `calcul.proto`

Le fichier `src/main/proto/calcul.proto` définit le service `calcul.Calcul` (méthode `Calculer`, plus la méthode `Table` ajoutée en E.3) et les messages `CalculRequest` et `CalculReponse`. Le plugin `protobuf-maven-plugin` (`io.github.ascopes`, 4.0.3) lance `protoc` à chaque compilation.

**B.3 : compilation et code généré**

![Sortie de mvn clean compile](captures/tp6/01-mvn-clean-compile-protobuf.png)

![CalculGrpc.java ouvert sur CalculImplBase](captures/tp6/02-calculgrpc-intellij.png)

**Question B.1.** Si l'on renumérote `resultat` en 3 et `b` en 4 sans recompiler le client, le client déjà déployé continue d'interpréter le numéro 3 comme `b` (un entier) alors que le serveur y envoie un `double` : le type sur le fil ne correspond plus, la valeur est ignorée ou mal lue. Si l'on **renomme** `resultat` en `valeur` en gardant le numéro 4, rien ne change sur le réseau, car seul le numéro voyage, jamais le nom. Règle : on ne change jamais le numéro ni le type d'un champ déjà déployé ; on peut renommer un champ et en ajouter avec un nouveau numéro.

**Question B.2.** Le risque est que les deux copies du `.proto` divergent : chaque module compile sans erreur, mais les deux services ne parlent plus la même langue, et l'erreur n'apparaît qu'à l'exécution. Organisation plus sûre : un module Maven `calcul-api` qui contient seulement le `.proto` et le plugin, et dont dépendent `calcul-service` et `historique-service` : le contrat n'existe alors qu'une fois.

---

## Partie C : calcul-service devient un serveur gRPC

`CalculGrpcService` (annotée `@GrpcService`) étend `CalculGrpc.CalculImplBase` et délègue à `Calculatrice`. `CalculGrpcConfig` déclare un `GrpcExceptionHandler` qui traduit `ArithmeticException` et `IllegalArgumentException` en statut `INVALID_ARGUMENT`. Le port gRPC (`spring.grpc.server.port=9091`) est dans le fichier local ; la seconde instance reçoit `--server.port=8083 --spring.grpc.server.port=9093`.

**C.4 : démarrage des six programmes** (deux instances de `calcul-service` : Tomcat et serveur gRPC)

![Six programmes démarrés](captures/tp6/03-six-programmes-demarres.png)

**Eureka : métadonnée `grpc.port` des deux instances** (`http://localhost:8761/eureka/apps/CALCUL-SERVICE`)

![Eureka avec grpc.port 9091 et 9093](captures/tp6/04-eureka-grpc-port.png)

### C.5 : tests avec Postman

Liste des méthodes obtenue par réflexion :

![Réflexion gRPC dans Postman](captures/tp6/06-postman-reflexion.png)

| N° | Adresse | Message envoyé | Statut gRPC | Réponse obtenue |
|---|---|---|---|---|
| 1 | localhost:9091 | `{"operateur":"somme","a":8,"b":2}` | 0 OK | `resultat` 10, `port` 8081 |
| 2 | localhost:9093 | `{"operateur":"produit","a":6,"b":7}` | 0 OK | `resultat` 42, `port` 8083 |
| 3 | localhost:9091 | `{"operateur":"division","a":7,"b":2}` | 0 OK | `resultat` 3.5, `port` 8081 |
| 4 | localhost:9091 | `{"operateur":"division","a":7,"b":0}` | 3 INVALID_ARGUMENT | `Erreur : Division par 0 impossible` |
| 5 | localhost:9091 | `{"operateur":"racine","a":9,"b":0}` | 3 INVALID_ARGUMENT | `Erreur : Operateur inconnu : racine` |
| 6 | localhost:9091 | `{"operateur":"somme","a":5000,"b":1}` | 3 INVALID_ARGUMENT | `Erreur : operande hors limite (max 2000)` |
| 7 | localhost:9091 | `{"operateur":"somme"}` | 0 OK | `a` 0, `b` 0, `resultat` 0, `port` 8081 |

Le test 7 montre les valeurs par défaut de Protobuf : un champ absent du message est lu comme 0 (ou comme la chaîne vide), il n'y a pas d'erreur.

Captures Postman des requêtes n° 1 et n° 4 :

![C.5 n°1](captures/tp6/07-c5-1.png)

![C.5 n°4](captures/tp6/10-c5-4.png)

Les sept requêtes ont été rejouées en ligne de commande avec `grpcurl` (même serveur, schéma obtenu par réflexion gRPC) : la sortie complète figure dans l'annexe C.5 en fin de document.

**Question C.1.** Les deux classes partagent la logique métier : toutes deux délèguent à `Calculatrice`. Elles se distinguent par le format (HTTP avec texte pour `CalculController`, Protobuf binaire sur HTTP/2 pour `CalculGrpcService`), par la façon de signaler les erreurs (code 400 et texte, ou statut gRPC) et par l'outil de test (Swagger UI, ou Postman). Le calcul n'est écrit qu'une fois, dans `Calculatrice`, pour ne le corriger qu'à un seul endroit. La vérification de la limite et le choix de l'opérateur, aujourd'hui écrits deux fois, devraient aussi être déplacés dans la couche métier (dans `Calculatrice` ou une classe de service commune) appelée par les deux.

**Question C.2.** En gRPC, le message d'erreur n'est pas dans un message `CalculReponse` mais dans le **statut** de l'appel (`Status.INVALID_ARGUMENT.withDescription(...)`). Le client le lit dans la `StatusRuntimeException` avec `e.getStatus().getDescription()` (et le code avec `e.getStatus().getCode()`).

**Question C.3.** Postman a interrogé le service de **réflexion** gRPC du serveur (fourni par `grpc-services`), qui décrit ses services, ses méthodes et ses messages : il en a déduit `calcul.Calcul/Calculer` et le schéma du message. En production, la laisser activée n'est pas prudente : elle expose toute la description de l'API à n'importe quel client qui se connecte, ce qui facilite l'exploration par un attaquant ; on la désactive (`spring.grpc.server.reflection.enabled=false`) ou on la protège.

---

## Partie D : historique-service appelle calcul-service en gRPC

`CalculGrpcClient` (paquetage `client`) cherche les instances de `calcul-service` avec `DiscoveryClient`, les sollicite à tour de rôle, lit `grpc.port` dans les métadonnées et garde un `ManagedChannel` par adresse. `OperationController` utilise ce client à la place de l'interface OpenFeign `CalculClient` (conservée mais inutilisée).

### D.4 : requêtes sur historique-service (port 8082)

| N° | Requête | Corps | Statut | Réponse obtenue |
|---|---|---|---|---|
| 1 | POST /operations | `{"operateur":"somme","a":8,"b":2}` | 201 | `resultat` 10.0 |
| 2 | POST /operations | `{"operateur":"produit","a":6,"b":7}` | 201 | `resultat` 42.0 |
| 3 | POST /operations | `{"operateur":"division","a":7,"b":2}` | 201 | `resultat` 3.5 |
| 4 | POST /operations | `{"operateur":"division","a":7,"b":0}` | 400 | `Erreur : Division par 0 impossible` |
| 5 | POST /operations | `{"operateur":"racine","a":9,"b":0}` | 400 | `Operateur inconnu : racine` |
| 6 | POST /operations | `{"operateur":"produit","a":5000,"b":2}` | 400 | `Erreur : operande hors limite (max 2000)` |
| 7 | GET /operations | aucun | 200 | tableau des opérations enregistrées |
| 8 | PUT /operations/2 | `{"operateur":"somme","a":6,"b":7}` | 200 | `resultat` 13.0 (recalcul par gRPC) |

La sortie complète de ces requêtes figure en annexe.

![D.4 n°1](captures/tp6/14-d4-1.png)

![D.4 n°4](captures/tp6/17-d4-4.png)

Traces gRPC dans les consoles de `calcul-service` (alternance entre 8081 et 8083) :

![Traces des deux instances de calcul-service](captures/tp6/22-d4-traces-calcul.png)

Traces dans `historique-service` (`gRPC -> ...:9091` et `...:9093`) :

![Traces d'historique-service](captures/tp6/23-d4-traces-historique.png)

**Question D.1.** Le tour de rôle écrit dans `CalculGrpcClient` fait alterner les instances : sur six requêtes, trois sont traitées par chaque instance, comme au TP4 avec Spring Cloud LoadBalancer, mais ici le mécanisme est écrit à la main. La console d'`historique-service` affiche six lignes `gRPC ->`, et seulement **deux canaux** sont créés : `computeIfAbsent` crée un canal par adresse distincte (`hôte:9091` et `hôte:9093`) et le réutilise ensuite.

**Question D.2.** Avec la clé `grpc.prt` (fautive), `getMetadata().getOrDefault("grpc.port", "9090")` retourne la valeur de repli 9090. Rien n'écoute sur le port 9090 : l'appel échoue en `UNAVAILABLE`, `OperationController` le traduit en **HTTP 503** avec le message `calcul-service injoignable (gRPC UNAVAILABLE)`.

**Question D.3.** Dans `OperationController`, on a changé : l'attribut (`CalculGrpcClient` à la place de `CalculClient`), les imports (`io.grpc.Status`, `StatusRuntimeException`, `CalculReponse` à la place de `FeignException`) et la méthode privée `calculer`, qui attrape maintenant `StatusRuntimeException` (code `INVALID_ARGUMENT` pour le 400, autres codes pour le 503) et `IllegalStateException` (aucune instance). La conversion `Double.parseDouble(corps)` a disparu : la réponse `CalculReponse` est typée et `getResultat()` retourne directement un `double`, alors qu'avec Feign la réponse était un texte.

**Question D.4.** Deux améliorations de `CalculGrpcClient` : (1) réessayer sur une autre instance quand l'appel échoue en `UNAVAILABLE` ; (2) activer le contrôle de santé côté client (`spring.grpc.client.channels.<nom>.health.enabled`) pour ne plus utiliser une instance déclarée non saine. Au TP4, Spring Cloud LoadBalancer s'appuyait aussi sur une liste d'instances en cache (`spring.cloud.loadbalancer.cache.ttl=5s`) et pouvait écarter les instances non disponibles et réessayer sur une autre.

### D.5 : arrêt de l'instance 8083

Les statuts obtenus immédiatement après l'arrêt de l'instance 8083, puis après 40 secondes, figurent dans la capture et dans l'annexe.

![D.5 : statuts pendant et après l'arrêt](captures/tp6/24-d5-statuts.png)

> [!NOTE]
> **Résultat observé** : les quatre requêtes envoyées immédiatement après l'arrêt, puis les quatre envoyées 40 secondes plus tard, ont toutes répondu 201 ; aucun 503 n'a été obtenu. Le 503 attendu (`UNAVAILABLE`) se produit quand la copie locale de l'annuaire d'`historique-service` contient encore l'instance arrêtée et que le tour de rôle la choisit. Avec les intervalles de 5 secondes du dépôt de configuration (`registry-fetch-interval-seconds=5`) et l'arrêt propre de l'instance, qui se désinscrit d'Eureka, cette fenêtre est très courte et n'a pas été observée ici. Une fois l'instance retirée de la liste, `getInstances` ne retourne plus que 8081. Après la relance de 8083, Eureka publie de nouveau les deux ports gRPC (9091 et 9093), et le canal existant se reconnecte tout seul.

---

## Partie E : passerelle et dépôt de configuration

### E.1 : rien n'a changé pour le client (passerelle, port 8888)

![E.1 n°1 : création par la passerelle](captures/tp6/25-e1-1.png)

![E.1 n°4 : routes de la passerelle](captures/tp6/28-e1-4.png)

Les résultats complets des quatre requêtes figurent en annexe. Les quatre routes de la passerelle sont des routes dynamiques `lb://...` (HTTP) : aucune ne cible un port gRPC. La route de `calcul-service` affiche seulement, dans son champ `metadata`, la valeur `grpc.port` recopiée depuis Eureka : c'est une information sur l'instance, qui n'intervient pas dans le routage.

**Question E.1.** Pas avec la configuration de ce TP : la passerelle ne route que du HTTP/1.1 vers les ports REST et ne connaît pas les ports 9091 et 9093. Il faudrait un proxy compatible HTTP/2 : par exemple Envoy avec le filtre gRPC-Web (pour un navigateur), ou la passerelle configurée en HTTP/2 avec TLS et des routes vers les ports gRPC.

### E.2 : limite modifiée dans le dépôt (500), puis `refresh` de l'instance 8081

![POST /actuator/refresh sur 8081](captures/tp6/29-e2-refresh-8081.png)

![E.2 n°1 : Postman sur 9091](captures/tp6/30-e2-1-postman-9091.png)

![E.2 n°2 : Postman sur 9093](captures/tp6/31-e2-2-postman-9093.png)

Les résultats des requêtes n° 3 et 4 (via `historique-service`, avant puis après le `refresh` de 8083) figurent en annexe.

**Question E.2.** Avec `@Value` dans un bean `@RefreshScope` (TP5), la valeur est lue **à la création du bean** : le `refresh` détruit le bean et le recrée à la requête suivante avec la nouvelle valeur. `CalculGrpcService` lit l'`Environment` à **chaque appel**. L'approche `Environment` convient à un bean qui ne doit pas être enveloppé dans un proxy (Spring gRPC a besoin du vrai `BindableService`). Son inconvénient : relire et convertir la propriété à chaque appel coûte plus qu'un champ déjà lu, ce qui pèse pour une propriété lue des milliers de fois par seconde.

**Question E.3.**

| Mode | Client | Contrat | Adresse |
|---|---|---|---|
| REST direct (TP3) | Swagger UI, navigateur ou autre client | Annotations de `CalculController`, implicites | URL fournie par le client (ou par la passerelle) |
| REST par OpenFeign (TP4) | `historique-service` | Interface `CalculClient` (annotations Spring MVC) | Nom `CALCUL-SERVICE` résolu par LoadBalancer et Eureka |
| gRPC (ce TP) | `CalculGrpcClient` dans `historique-service` | Fichier `calcul.proto` | `DiscoveryClient.getInstances` + métadonnée `grpc.port` |

Si l'on ne devait en garder que deux : REST direct (pour les clients extérieurs, via la passerelle) et gRPC (pour l'interne). OpenFeign serait supprimé : il fait doublon avec gRPC pour l'appel interne, avec un contrat implicite et moins efficace.

**Question E.4.** En REST, on obtiendrait la table de multiplication avec une requête par ligne (b requêtes HTTP, par exemple 10), ou avec une seule requête qui renvoie un tableau complet d'un coup. Un vrai flux est possible avec SSE ou WebSocket. Un flux **client** (streaming client) aurait du sens pour envoyer à la calculatrice une longue série de valeurs à cumuler (somme d'un grand nombre d'opérandes, import d'un lot d'opérations) sans ouvrir une requête par valeur.

---

## Questions de synthèse

1. **Tableau A.3, étape d'observation.** Contrat : B.1 et B.3 (`calcul.proto`, classes générées). Format : C.5 (réponse typée, `resultat` en `double`) et D.3. Transport : C.4 et D.4 (un canal HTTP/2 par instance, réutilisé). Code client : B.3 et D.2 (`CalculBlockingStub` générée). Choix de l'instance : D.4 (tour de rôle écrit à la main). Port(s) de calcul-service : C.4 et la capture Eureka. Erreurs d'appel : D.4 et D.5 (400, 503). Erreurs côté service : C.5 n° 4 (`INVALID_ARGUMENT`). Test direct : C.5 (Postman). Dépendances Maven : B.2 et D.1. Configuration : C.3 et E.2. API REST inchangée : C.4 (Swagger 8081) et E.1.
2. **Trajet de `POST :8888/historique-service/operations` (`{"operateur":"somme","a":1,"b":2}`).** (1) Swagger UI envoie la requête en HTTP/1.1 avec un corps JSON à la passerelle (8888). (2) La passerelle demande à Eureka les instances de HISTORIQUE-SERVICE (route dynamique), retire le préfixe du chemin et transmet en HTTP à `historique-service` (8082). (3) `OperationController.creer` vérifie la limite d'historique (propriétés du dépôt Git), puis appelle `CalculGrpcClient.calculer("somme", 1, 2)`. (4) `CalculGrpcClient` interroge sa copie locale de l'annuaire (`DiscoveryClient.getInstances("calcul-service")`), choisit une instance à tour de rôle et lit sa métadonnée `grpc.port`. (5) Il envoie `CalculRequest{operateur, a, b}` en Protobuf binaire sur HTTP/2 à cette instance (9091 ou 9093), où `CalculGrpcService.calculer` appelle `Calculatrice.somme`. (6) La réponse `CalculReponse{..., resultat: 3.0, port}` (statut gRPC OK) revient par le même canal ; `historique-service` enregistre l'opération, répond HTTP 201 avec l'en-tête `Location` et le JSON de l'opération, la passerelle le retransmet et Swagger UI l'affiche.
3. **Erreurs devenues erreurs de compilation.** Appeler une méthode absente du contrat (par exemple `calculerr`) ; utiliser un champ ou un setter inexistant (`setResultatt`) ; passer un type incorrect (un `String` pour `a`, qui est un `int32`). Au TP4, une faute dans `@GetMapping("/calcul/{operateur}")` ou dans un nom de paramètre ne se voyait qu'à l'exécution.
4. **`CalculGrpcClient` par rapport à LoadBalancer.** Il fait : choisir l'instance à tour de rôle, lire le port gRPC dans les métadonnées, garder un canal par instance. Il ne fait pas : de cache de la liste propre ni de TTL réglable, de contrôle de santé des instances, de réessai en cas d'échec, de statistiques.
5. **Rôle de `grpc.port`.** Eureka ne connaît que l'adresse et le port HTTP ; la métadonnée donne au client le port gRPC de chaque instance. Si deux instances sur la même machine avaient le même port gRPC, la seconde ne pourrait pas démarrer (`Address already in use`) : un port ne peut être ouvert que par un seul processus.
6. **Classement des propriétés.** `spring.grpc.server.port` : fichier local, car sa valeur est propre à chaque instance (comme `server.port`). `eureka.instance.metadata-map.grpc.port` : dépôt Git, car la ligne est identique pour toutes (`${spring.grpc.server.port}` est résolu localement). La limite `calcul.max-operande` du dépôt agit sur les appels gRPC sans redémarrage, parce que `CalculGrpcService` la relit dans l'`Environment` à chaque appel, et qu'un `POST /actuator/refresh` met l'`Environment` à jour.
7. **Ajouter une opération `puissance`.** Fichiers touchés dans l'ordre : `Calculatrice.java` (la méthode), `CalculGrpcService.java` (un `case "puissance"`), `CalculController.java` (le point REST), puis `OperationController.java` d'`historique-service` (la liste des opérateurs acceptés). Aucun fichier généré ne change tant qu'on reste sur la méthode `Calculer` avec le champ `operateur` ; si l'on ajoutait une méthode `rpc` dédiée, `calcul.proto` (dans les deux modules) changerait et les classes générées seraient régénérées.
8. **REST ou gRPC.** On garde REST/JSON pour une API publique consommée par des navigateurs ou des clients variés, et quand la lisibilité et le débogage comptent plus que la performance. gRPC s'impose pour des appels internes très fréquents et à faible latence, et pour le streaming ou un contrat fort commun à plusieurs langages. La frontière : REST à l'extérieur (passerelle), gRPC à l'intérieur entre microservices.
9. **Classes générées.** Côté serveur : `CalculGrpc.CalculImplBase`, étendue par `CalculGrpcService`. Côté client : `CalculGrpc.CalculBlockingStub`, utilisée par `CalculGrpcClient`. Les deux viennent du même fichier `calcul.proto`, compilé par `protoc` et le plugin `protoc-gen-grpc-java` lors de `mvn compile` (les messages `CalculRequest` et `CalculReponse` par `protoc`).
10. **Construire et lancer sans IntelliJ.** À la racine : `bash eureka-service/mvnw -f pom.xml clean package -DskipTests` (une seule commande Maven construit les cinq modules et lance `protoc` dans les deux qui en ont besoin). Puis, dans l'ordre, chacun dans son terminal : `java -jar eureka-service/target/eureka-service-0.0.1-SNAPSHOT.jar` ; `java -jar config-service/target/config-service-0.0.1-SNAPSHOT.jar` ; `java -jar calcul-service/target/calcul-service-0.0.1-SNAPSHOT.jar` (REST 8081, gRPC 9091) ; la même chose avec `--server.port=8083 --spring.grpc.server.port=9093` (REST 8083, gRPC 9093) ; `java -jar historique-service/target/historique-service-0.0.1-SNAPSHOT.jar` ; `java -jar gateway-service/target/gateway-service-0.0.1-SNAPSHOT.jar`.
11. **Sécurité.** Sans TLS, les échanges passent en clair et peuvent être lus ou modifiés sur le réseau : on active TLS avec les SSL bundles de Spring Boot. Sans authentification, n'importe quel client qui atteint le port peut appeler le service : on ajoute l'authentification avec Spring Security (jeton, JWT ou mTLS). La réflexion activée expose la description complète de l'API : on la désactive (`spring.grpc.server.reflection.enabled=false`).
12. **Comparaison avec le TP4.** Au TP4, le segment interne `historique-service` → `calcul-service` était une requête HTTP `GET /calcul/{operateur}?a=..&b=..` (OpenFeign, réponse en texte). Dans ce TP, ce segment est devenu un appel gRPC (HTTP/2, messages Protobuf binaires). Les segments client → passerelle → `historique-service` restent en HTTP/JSON et sont visibles du client ; seul le segment interne a changé de protocole, et il n'est pas visible du client.

---

## Annexe : sortie des tests

<details>
<summary><b>Afficher la sortie complète (D.4, D.5, E.1, E.2)</b></summary>

```
### Remise a zero de historique-service
Historique au depart : []

### D.4 : requetes sur historique-service (port 8082)
1 POST somme 8,2
{"id":1,"operateur":"somme","a":8,"b":2,"resultat":10.0} [HTTP 201]
2 POST produit 6,7
{"id":2,"operateur":"produit","a":6,"b":7,"resultat":42.0} [HTTP 201]
3 POST division 7,2
{"id":3,"operateur":"division","a":7,"b":2,"resultat":3.5} [HTTP 201]
4 POST division 7,0
{"erreur":"Erreur : Division par 0 impossible"} [HTTP 400]
5 POST racine 9,0
{"erreur":"Operateur inconnu : racine"} [HTTP 400]
6 POST produit 5000,2
{"erreur":"Erreur : operande hors limite (max 2000)"} [HTTP 400]
7 GET /operations
[{"id":1,"operateur":"somme","a":8,"b":2,"resultat":10.0},{"id":2,"operateur":"produit","a":6,"b":7,"resultat":42.0},{"id":3,"operateur":"division","a":7,"b":2,"resultat":3.5}] [HTTP 200]
8 PUT /operations/2 somme 6,7
{"id":2,"operateur":"somme","a":6,"b":7,"resultat":13.0} [HTTP 200]

### D.4 : traces gRPC dans calcul-service (8081 puis 8083)
== calcul-8081
[calcul-service:8081] gRPC division 7,0
[calcul-service:8081] gRPC soustraction 10,4
[calcul-service:8081] gRPC division 7,2
== calcul-8083
[calcul-service:8083] gRPC produit 6,7
[calcul-service:8083] gRPC division 7,0
[calcul-service:8083] gRPC somme 6,7

### D.4 : traces gRPC dans historique-service
[historique-service] gRPC -> 127.0.0.1:9093 : somme
[historique-service] gRPC -> 127.0.0.1:9093 : produit
[historique-service] gRPC -> 127.0.0.1:9091 : division
[historique-service] gRPC -> 127.0.0.1:9093 : division
[historique-service] gRPC -> 127.0.0.1:9091 : produit

### D.5 : arret de l'instance 8083
Instance 8083 arretee
Immediatement apres l'arret : 201 201 201 201 
Apres 40 secondes          : 201 201 201 201 
Relance de l'instance 8083 ...
Ports gRPC dans Eureka : <grpc.port>9093 <grpc.port>9091 

### E.1 : requetes par la passerelle (port 8888)
1 POST /historique-service/operations soustraction 10,4
HTTP/1.1 201 Created
Location: http://localhost:8888/historique-service/operations/12
{"id":12,"operateur":"soustraction","a":10,"b":4,"resultat":6.0}
2 GET /calcul-service/calcul/somme?a=2&b=3
5 [HTTP 200]
3 GET /historique-service/operations
[HTTP 200]
4 GET /actuator/gateway/routes (identifiants et destinations)
"route_id":"ReactiveCompositeDiscoveryClient_CALCUL-SERVICE"
"uri":"lb://CALCUL-SERVICE"
"route_id":"ReactiveCompositeDiscoveryClient_GATEWAY-SERVICE"
"uri":"lb://GATEWAY-SERVICE"
"route_id":"ReactiveCompositeDiscoveryClient_HISTORIQUE-SERVICE"
"uri":"lb://HISTORIQUE-SERVICE"
"route_id":"ReactiveCompositeDiscoveryClient_CONFIG-SERVICE"
"uri":"lb://CONFIG-SERVICE"

### E.2 : limite abaissee a 500 dans le depot de configuration
2b276c0 Limite de calcul-service abaissee a 500
POST /actuator/refresh sur 8081 : ["config.client.version","calcul.message","calcul.max-operande"]

>>> MAINTENANT, dans Postman (gRPC, methode Calculer), message {"operateur":"somme","a":600,"b":1} :
>>>   localhost:9091  -> attendu : 3 INVALID_ARGUMENT  (capture 30-e2-1-postman-9091.png)
>>>   localhost:9093  -> attendu : 0 OK, resultat 601  (capture 31-e2-2-postman-9093.png)
>>> Quand c'est fait (ou pour passer), appuyez sur Entree : 
E.2 n 3 : via historique-service, 8081 rafraichie et 8083 non rafraichie
{"id":13,"operateur":"somme","a":600,"b":1,"resultat":601.0} [HTTP 201]
{"erreur":"Erreur : operande hors limite (max 500)"} [HTTP 400]
{"id":14,"operateur":"somme","a":600,"b":1,"resultat":601.0} [HTTP 201]
{"erreur":"Erreur : operande hors limite (max 500)"} [HTTP 400]
POST /actuator/refresh sur 8083 : ["config.client.version","calcul.message","calcul.max-operande"]
E.2 n 4 : apres le refresh des deux instances
{"erreur":"Erreur : operande hors limite (max 500)"} [HTTP 400]
{"erreur":"Erreur : operande hors limite (max 500)"} [HTTP 400]
{"erreur":"Erreur : operande hors limite (max 500)"} [HTTP 400]
{"erreur":"Erreur : operande hors limite (max 500)"} [HTTP 400]

### Retour de la limite a 2000
db682c7 Limite de calcul-service remise a 2000
2b276c0 Limite de calcul-service abaissee a 500
de7924e Port gRPC de calcul-service publie dans Eureka
06b412c TP6 : retour a la configuration par defaut
ab7e6c4 Test E.3 : deuxieme message
9b00716 Test E.3 : message modifie
89f2672 Limite d'historique-service abaissee a 2, nom d'equipe modifie
46ad67e Limite de calcul-service relevee a 2000
49952bb Configuration initiale de la calculatrice

### FIN DES TESTS
```

</details>

## Annexe C.5 : sortie de grpcurl

<details>
<summary><b>Afficher la sortie des sept tests</b></summary>

```
--- Test 1 : localhost:9091 {"operateur":"somme","a":8,"b":2}
{
  "operateur": "somme",
  "a": 8,
  "b": 2,
  "resultat": 10,
  "port": 8081
}
--- Test 2 : localhost:9093 {"operateur":"produit","a":6,"b":7}
{
  "operateur": "produit",
  "a": 6,
  "b": 7,
  "resultat": 42,
  "port": 8083
}
--- Test 3 : localhost:9091 {"operateur":"division","a":7,"b":2}
{
  "operateur": "division",
  "a": 7,
  "b": 2,
  "resultat": 3.5,
  "port": 8081
}
--- Test 4 : localhost:9091 {"operateur":"division","a":7,"b":0}
ERROR:
  Code: InvalidArgument
  Message: Erreur : Division par 0 impossible
--- Test 5 : localhost:9091 {"operateur":"racine","a":9,"b":0}
ERROR:
  Code: InvalidArgument
  Message: Erreur : Operateur inconnu : racine
--- Test 6 : localhost:9091 {"operateur":"somme","a":5000,"b":1}
ERROR:
  Code: InvalidArgument
  Message: Erreur : operande hors limite (max 2000)
--- Test 7 : localhost:9091 {"operateur":"somme"}
{
  "operateur": "somme",
  "a": 0,
  "b": 0,
  "resultat": 0,
  "port": 8081
}
```

</details>


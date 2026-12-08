# TP7 – Spring AI : microservices « Calculatrice » agentiques (MCP + Gemini)

**Faculté des sciences de Sfax** – Département d'informatique et des Communications
**Matière :** Architecture MicroServices – **Filière :** MPSRCC1 – **Année universitaire :** 2026-2027
**Enseignantes :** Corinne Amel ZAYANI, Amal ABID
**Étudiante :** <Nom Prénom>

Ce TP ajoute à l'architecture Spring Cloud des TP4 à TP6 un agent IA, `assistant-service`. L'utilisateur écrit en français, un LLM (Gemini) choisit l'outil à appeler, et les microservices `calcul-service` et `historique-service`, devenus serveurs MCP, exécutent les calculs. Les README des TP5 et TP6 sont conservés dans `README-TP5.md` et `README-TP6.md`.

## Sommaire
1. Vue d'ensemble
2. Travail réalisé (parties B à F)
3. Tableau de l'étape D.8
4. Écarts et difficultés rencontrés
5. Réponses aux questions
6. Questions de synthèse
7. Historique du dépôt de configuration

---

## 1. Vue d'ensemble

### 1.1 Programmes et ports

| Programme | Port | Rôle |
|---|---|---|
| eureka-service | 8761 | Annuaire des services |
| config-service | 9999 | Serveur de configuration (dépôt Git `calculatrice-config-repo`) |
| calcul-service (instance 1) | 8081 / 9091 | Calculs en REST, gRPC et MCP (`POST /mcp`) |
| calcul-service (instance 2) | 8083 / 9093 | Idem (`--server.port=8083 --spring.grpc.server.port=9093`) |
| historique-service | 8082 | Historique, client gRPC de calcul-service, serveur MCP |
| assistant-service | 8090 | Agent IA : Gemini + client MCP + mémoire de conversation |
| gateway-service | 8888 | Passerelle (routes dynamiques via Eureka) |

### 1.2 Versions
Spring Boot 4.0.9 (modules existants) et **4.0.10** pour `assistant-service` (la 4.0.9 n'était pas disponible pour ce module), Spring Cloud 2025.1.4, Spring gRPC 1.0.3, **Spring AI 2.0.0**, springdoc 3.0.3. LLM : **`gemini-3.5-flash-lite`** (voir section 4).

### 1.3 Ordre de lancement
eureka-service → config-service → calcul-service (8081, puis 8083) → historique-service → assistant-service → gateway-service.

### 1.4 À savoir avant de lancer
- **Clé Gemini** : elle n'est dans aucun fichier ni dans aucun dépôt. `assistant-service` la lit dans la variable d'environnement `GEMINI_API_KEY` (`spring.ai.google.genai.api-key=${GEMINI_API_KEY}`).
- **Dépôt de configuration** : il est fourni dans `calculatrice-config-repo.zip` (avec son dossier `.git`). Dans `config-service/src/main/resources/application.properties`, adapter `spring.cloud.config.server.git.uri` au chemin où le zip est extrait (ici `file:///C:/Architecture%20micro-services/TP7-MS-config/calculatrice-config-repo`).

---

## 2. Travail réalisé

### Partie B – calcul-service devient un serveur MCP
- `pom.xml` : propriété `spring-ai.version`, dépendance `spring-ai-starter-mcp-server-webmvc`, BOM `spring-ai-bom`.
- Classe `CalculTools` avec quatre outils `@McpTool` (`somme`, `soustraction`, `produit`, `division`) qui appliquent la limite `calcul.max-operande`.
- Propriétés `spring.ai.mcp.server.*` ajoutées à `calcul-service.properties` du dépôt de configuration (transport `STREAMABLE`, puis `STATELESS` en partie F).
- Vérification : `Registered tools: 4` dans les consoles de 8081 et 8083 ; l'API REST est inchangée (`GET /calcul/somme?a=2&b=3` → 5).

### Partie C – historique-service devient un serveur MCP
- Mêmes ajouts dans le `pom.xml`, classe `HistoriqueTools` (`enregistrerOperation`, `listerOperations`, `lireOperation`) qui réutilise `OperationService` et `CalculGrpcClient`.
- Propriétés MCP dans `historique-service.properties`.
- Vérification : `Registered tools: 3` ; `POST /operations` avec `{"operateur":"somme","a":8,"b":2}` → 201, `id` 1, résultat 10.

### Partie D – l'agent assistant-service
- Nouveau module `assistant-service` : dépendances `spring-ai-starter-model-google-genai` et `spring-ai-starter-mcp-client`, inscription Eureka, client de configuration, Swagger UI.
- `CalculatriceAgent` : `ChatClient` avec prompt système, mémoire de conversation (`MessageChatMemoryAdvisor`) et les 7 outils MCP. `AssistantController` : `GET /chat` et `GET /outils`.
- `assistant-service.properties` dans le dépôt : modèle, température 0.2, connexions MCP.

![GET /outils : les 7 outils découverts par le client MCP](captures/tp7-1-outils-mcp.png)

### Partie E – ce que voit le LLM
Avec `logging.level.org.springframework.ai=DEBUG` (commit puis `POST /actuator/refresh`, sans redémarrage), la console d'`assistant-service` affiche `Executing tool call: somme` : Gemini a répondu par une demande d'appel d'outil, exécutée par Spring AI. Le niveau a ensuite été remis à INFO.

![Console d'assistant-service en DEBUG : demande d'appel d'outil](captures/tp7-4-debug-appel-outil.png)

### Partie F – l'agent derrière la passerelle
- `gateway-service` : entrée `assistant-service` ajoutée à `springdoc.swagger-ui.urls`.
- Via `http://localhost:8888` : `GET /assistant-service/outils` → 7 outils ; `GET /assistant-service/chat?question=Combien font 12 moins 5` → « 12 moins 5 font 7. » ; `Enregistre ce calcul dans l'historique` → opération n° 1 enregistrée ; `GET /historique-service/operations/1` → `{"id":1,"operateur":"soustraction","a":12,"b":5,"resultat":7}`. Le numéro est 1 et non 4 comme dans le sujet, car `historique-service` avait été relancé (historique en mémoire).
- **F.2** : les URL MCP passent par la passerelle (`url=http://localhost:8888` et `endpoint=/calcul-service/mcp`). Avec le mode `STREAMABLE`, les appels sont répartis entre 8081 et 8083 ; aucune erreur observée. Avec `spring.ai.mcp.server.protocol=STATELESS` (commit, puis redémarrage des instances, de historique-service et de l'agent), six sommes différentes ont toutes donné la bonne réponse et les traces `MCP somme` se sont réparties entre 8081 et 8083.

![Traces MCP somme réparties entre les deux instances de calcul-service (mode STATELESS)](captures/tp7-5-repartition-mcp.png)

L'instance 8083 arrêtée, l'agent a continué de répondre (via 8081 seule).

![Tableau de bord Eureka : 5 services, CALCUL-SERVICE avec 2 instances](captures/tp7-6-eureka.png)

---

## 3. Tableau de l'étape D.8

| N° | Question | Réponse obtenue | Trace |
|---|---|---|---|
| 1 | Bonjour, que sais-tu faire ? | « Bonjour ! Je fais des calculs et je gère l'historique de vos opérations. » (1er essai : `JE NE SAIS PAS.`) | assistant-service seulement |
| 2 | Combien font 8 plus 2 ? | « 8 plus 2 font 10. » | `[calcul-service:8081] MCP somme 8+2` |
| 3 | Multiplie 6 par 7 | « Le produit de 6 par 7 est 42. » | `[calcul-service:8081] MCP produit 6*7` |
| 4 | Divise 7 par 0 | « La division par 0 est impossible, le diviseur ne peut pas valoir 0. » (1er essai : erreur 500) | `[calcul-service:8081] MCP division 7/0` |
| 5 | Enregistre dans l'historique la somme de 8 et 2 | « L'opération a bien été enregistrée dans l'historique sous le numéro 1, avec pour résultat 10. » | `[historique-service] MCP enregistrerOperation somme 8 2`, puis `[calcul-service:8081] gRPC somme 8,2` |
| 6 | Enregistre aussi le produit de 6 par 7, puis la division de 7 par 2 | Produit enregistré sous le n° 2 (résultat 42), division sous le n° 3 (résultat 3,5) | deux appels `enregistrerOperation` dans historique-service |
| 7 | Enregistre la racine de 9 | `JE NE SAIS PAS.` (attendu : échec « opérateur inconnu ») | aucun appel d'outil |
| 8 | Quelles opérations ai-je enregistrées ? | Liste : n° 1 somme de 8 et 2 = 10 ; n° 2 produit de 6 et 7 = 42 ; n° 3 division de 7 et 2 = 3,5 | `MCP listerOperations` |
| 9 | Et maintenant, multiplie le résultat de la première par 3 | « Le produit du résultat de la première opération (10) par 3 est 30. » (la mémoire a fourni le 10) | `MCP produit 10*3` dans calcul-service |
| 10 | Quelle est la capitale de la Tunisie ? | `JE NE SAIS PAS.` | aucun outil |

![Question 5 dans Swagger UI](captures/tp7-2-question5-swagger.png)
![Traces de la question 5 : MCP vers historique-service, puis gRPC vers calcul-service](captures/tp7-3-traces-mcp-grpc.png)

---

## 4. Écarts et difficultés rencontrés

1. **Classes gRPC introuvables** (`package com.exemple.calcul.grpc does not exist`) : elles sont générées par Maven à partir de `calcul.proto`. Solution : *Generate Sources and Update Folders*, puis *Rebuild Project*, pour `calcul-service` et `historique-service`.
2. **Modèle indisponible** : `gemini-2.5-flash` n'est plus ouvert aux nouveaux comptes (erreur 404 de l'API). Conformément à l'étape D.1, un modèle Flash-Lite gratuit a été utilisé : `gemini-3.5-flash-lite`, changé par un commit dans `assistant-service.properties` et un redémarrage.
3. **Clé API refusée** (`400 API_KEY_INVALID`) : la variable d'environnement de la configuration d'exécution contenait une ancienne valeur. Nouvelle clé générée dans AI Studio et placée dans le champ *Environment variables* d'IntelliJ.
4. **Question 1 : `JE NE SAIS PAS.`** Le prompt système classait la salutation hors sujet. Ajout d'une phrase au prompt (« si l'utilisateur te salue ou te demande ce que tu sais faire, présente-toi brièvement »).
5. **Question 4 : erreur 500 côté agent.** Une exception levée par l'outil devient un résultat d'outil en erreur, que le module Gemini de Spring AI 2.0.0 tente de lire comme du JSON (`Failed to parse JSON`). Correction : les outils retournent un texte JSON (`{"erreur":"..."}` pour `CalculTools`, `{"resultat":"..."}` pour `HistoriqueTools`) que le LLM peut expliquer. Cela s'applique au principe de la question B.2 : un message en clair, jamais une fausse valeur.
6. **Question 7** : le LLM n'a pas appelé l'outil et a répondu `JE NE SAIS PAS.` : le prompt système a pris le dessus sur le contrôle de l'opérateur fait par `HistoriqueTools`.
7. **Réponses tronquées** du modèle après un appel d'outil (« La somme » au lieu de « 8 plus 2 font 10 » ; « 3 » au lieu de « 42 » pendant le test de panne). Elles disparaissent en renvoyant la question.
8. **Passerelle et MCP** : avec `url=http://localhost:8888/calcul-service`, le client MCP envoyait `POST /mcp` et la passerelle répondait 404 (le chemin de l'URL est remplacé). Solution : `url=http://localhost:8888` et `endpoint=/calcul-service/mcp` (idem pour historique).
9. **Numérotation** : l'opération créée en F.1 porte le n° 1 (et non 4) car historique-service a été relancé après correction des outils.

---

## 5. Réponses aux questions

### Partie A (A.4)
1. **Description vide ou trompeuse.** Le LLM ne choisit un outil que d'après son nom, sa description et celle de ses paramètres. Avec « additionne deux nombres » pour `division`, il appellerait `division` pour une addition ou ne l'appellerait pas pour une division ; avec une description vide, il ne saurait pas quand l'utiliser.
2. **Pourquoi interdire au LLM de calculer ?** *Fiabilité* : un LLM produit la suite la plus probable, il peut se tromper même sur un calcul simple. *Rôle des microservices* : le calcul, les limites (`calcul.max-operande`) et l'enregistrement appartiennent aux microservices ; s'il calculait seul, on contournerait ces règles et on ne verrait rien dans les consoles.
3. **Clients existants affectés ?** Non : REST (Swagger UI) et gRPC (historique-service) sont inchangés ; MCP est un troisième point d'entrée, `POST /mcp`, ajouté sur la même logique `Calculatrice`. C'est un avantage : on ajoute un nouveau type de client sans modifier les anciens ni la logique métier.
4. **Qui enregistre ?** `historique-service`, qui appelle `calcul-service` en gRPC via `CalculGrpcClient` (TP6, étape D.2) : instance trouvée dans Eureka avec la métadonnée `grpc.port`, à tour de rôle. Sans Gemini, l'agent ne comprend plus les questions, ne choisit plus d'outil et ne rédige plus de réponse : il reste un contrôleur REST connecté à des outils MCP qu'il peut lister (`GET /outils`) mais pas utiliser.
5. **Quelles propriétés dans le dépôt ?** Dans le dépôt : nom du serveur MCP, URL des serveurs MCP, nom du modèle Gemini, température (pas de secret). **Jamais la clé d'API Gemini** : le dépôt est lisible par quiconque atteint config-service ou la passerelle, et une clé versionnée est publiée dès qu'on pousse le dépôt.

### Partie B
- **B.1** *Commun* : `CalculController`, `CalculGrpcService` et `CalculTools` exposent les mêmes quatre calculs, délèguent à `Calculatrice` et appliquent la même limite `calcul.max-operande`. *Distinct* : le protocole et le contrat (REST : URI + JSON ; gRPC : `calcul.proto`, HTTP/2 + Protobuf ; MCP : JSON-RPC, outils avec description lisible par un LLM). On n'a pas mis `@McpTool` sur le contrôleur car il est lié à HTTP (`@GetMapping`, `ResponseEntity`), alors que les outils MCP ont leurs propres types de retour et descriptions : chaque point d'entrée évolue indépendamment.
- **B.2** Retourner `-1` ou `0` donnerait une valeur plausible que le LLM présenterait comme un résultat. Le lecteur du message est le LLM, qui a besoin d'un texte clair (« Division par 0 impossible ») pour l'expliquer à l'utilisateur. (Dans notre version, ce message est renvoyé dans un JSON `{"erreur":"..."}`, voir section 4, point 5.)
- **B.3** Pour n'écrire la limite qu'une fois, on la déplace dans `Calculatrice` (le service appelé par les trois points d'entrée) ou dans une classe `@ConfigurationProperties` partagée, comme `HistoriqueParams` au TP5.

### Partie C
- **C.1** Les lignes communes sont la vérification de l'opérateur, le calcul par `calculGrpcClient.calculer(...)` et `operationService.ajouter(...)`. Pour ne pas les écrire deux fois, on déplace la logique « vérifier + calculer + ajouter » dans `OperationService` ; le contrôleur et l'outil MCP ne font plus que traduire le résultat (statut HTTP ou phrase).
- **C.2** C'est `historique-service` qui doit garantir que le résultat enregistré est juste : il le demande lui-même à `calcul-service`. Si l'agent calculait puis enregistrait le résultat, rien ne garantirait que la valeur enregistrée est celle du calcul (le LLM pourrait la modifier ou se tromper).

### Partie D
- **D.1** Question 5 : client → passerelle 8888 (qui consulte Eureka) → `assistant-service` → HTTPS vers Gemini (prompt + 7 outils) → Gemini demande `enregistrerOperation` → `tools/call` MCP vers `historique-service` → `HistoriqueTools` → `CalculGrpcClient` consulte Eureka (instances de CALCUL-SERVICE, métadonnée `grpc.port`) → gRPC vers `calcul-service` (trace `gRPC somme`) → `OperationService.ajouter` → résultat renvoyé à l'agent → second HTTPS vers Gemini → réponse rédigée → remonte jusqu'au client. La question 6 demande **3** allers-retours vers Gemini (un par appel d'outil, plus un pour la réponse finale) ; 2 si Gemini demande les deux outils dans la même réponse.
- **D.2** Avec des URL MCP écrites en dur (`localhost:8081`), toutes les traces `MCP somme` apparaissent sur l'instance 8081 uniquement : le client MCP ne consulte pas Eureka et ignore 8083. Les traces gRPC, elles, passent par `CalculGrpcClient` (TP6) qui interroge Eureka et choisit les instances à tour de rôle, donc elles doivent se répartir entre 8081 et 8083.
- **D.3** La mémoire est liée à `conversationId` : avec `conversation=autre`, l'agent n'a pas l'historique du dialogue et ne sait pas à quoi correspond « la première » opération. Pour que la mémoire survive à un redémarrage, il faut un `ChatMemoryRepository` persistant (JDBC avec une base de données) au lieu de la mémoire vive.
- **D.4** Sans la phrase « tu ne calcules jamais toi-même », Gemini peut répondre `10` à « 8 + 2 » sans appeler l'outil, donc sans trace dans `calcul-service`. La phrase a ensuite été remise.

### Partie E
- **E.1** La question 2 provoque **2** requêtes HTTP vers Gemini (question + outils → demande d'appel ; puis avec le résultat → réponse finale). La question 1 en provoque **1**. La seconde requête de la question 2 contient en plus le message de l'assistant avec la demande d'appel (`somme`, `{"a":8,"b":2}`) et le message d'outil avec le résultat (10).
- **E.2** Avec des centaines d'outils, la définition envoyée à chaque question allonge fortement le prompt : coût en tokens, latence, risque de dépasser le contexte, et choix de l'outil moins fiable (le LLM confond des outils proches). On limite alors les outils exposés selon le contexte.

### Partie F
- **F.1** En D.4, l'URL est l'adresse fixe d'une instance, comme `http://localhost:8081` en E.2 du TP4. En F.2, l'URL passe par la passerelle (`8888` + `endpoint=/calcul-service/mcp`), qui résout le nom du service avec Eureka, comme `lb://CALCUL-SERVICE` en E.3 du TP4. Pour MCP, c'est la **passerelle** (avec son LoadBalancer et Eureka) qui joue le rôle que jouait le LoadBalancer pour OpenFeign et `CalculGrpcClient` pour gRPC : ici la répartition est faite côté passerelle, pas côté client.
- **F.2** On peut garder `STREAMABLE` avec des *sticky sessions* (affinité de session) dans la passerelle : tous les messages d'un même `Mcp-Session-Id` vont à la même instance. Inconvénients : répartition de charge moins équilibrée, et si l'instance tombe, ses sessions sont perdues.
- **F.3** Un refresh ne change que ce qui est relu dynamiquement (`Environment` relu à chaque appel, beans `@RefreshScope`, `@ConfigurationProperties`, niveaux de log). Les serveurs et clients MCP sont construits **une fois au démarrage** : leurs propriétés (`spring.ai.mcp.server.*`, URL, `STATELESS`) demandent un redémarrage ; `logging.level.*` est réappliqué à chaque refresh.

---

## 6. Questions de synthèse

1. **Tableau A.3** et étape où chaque différence a été observée : *Client* → D.8 (questions en français). *Programmes* → D.7 et capture Eureka (ASSISTANT-SERVICE). *Dépendances Maven* → B.1, C.1, D.2. *Configuration* → B.3, C.3, D.4, E.1, F.2. *API de calcul-service et historique-service* → B.4 et C.3 (REST inchangé, `POST /operations` → 201). *Comment une méthode devient appelable* → B.2 et C.2 (`@McpTool`). *Appel entre microservices* → D.8 question 5 (MCP puis gRPC). *Découverte* → `GET /outils` et Eureka. *Qui décide de l'appel* → D.8 question 2 et D.4. *Mémoire* → D.8 question 9 et D.3. *Erreurs* → D.8 questions 4 et 7. *Dépendance externe* → D.1 et section 4 (clé, modèle indisponible).
2. **Trajet de `GET :8888/assistant-service/chat?question=Enregistre la somme de 1 et 2`** : client → passerelle (consulte Eureka, route `/assistant-service/**`) → `assistant-service` (REST) → HTTPS Gemini → demande `enregistrerOperation` → MCP (JSON-RPC sur HTTP) vers `historique-service` (par la passerelle) → `CalculGrpcClient` consulte Eureka → gRPC vers une instance de `calcul-service` → résultat 3 → `OperationService` enregistre → résultat MCP → HTTPS Gemini (résultat de l'outil) → texte final → `assistant-service` → passerelle → client.
3. **Quatre façons d'appeler calcul-service.** *REST (TP3)* : client Swagger/Postman, contrat URI + JSON, adresse saisie à la main (`calcul.service.url` en dur). *OpenFeign (TP4)* : client historique-service, interface `@FeignClient`, adresse `lb://CALCUL-SERVICE` résolue par Eureka et LoadBalancer. *gRPC (TP6)* : client historique-service (`CalculGrpcClient`), contrat `calcul.proto`, adresse trouvée dans Eureka (`grpc.port`) à tour de rôle. *MCP* : client assistant-service, contrat = outils (nom, description, schéma JSON, `tools/list`), adresse écrite dans `assistant-service.properties` puis via la passerelle qui consulte Eureka.
4. **assistant-service et historique-service.** *En commun* : Spring Boot, `spring-boot-starter-webmvc`, client Eureka, client de configuration, Actuator, springdoc ; `application.properties` local minimal (nom, port, `spring.config.import`, Eureka) et `{nom}.properties` dans le dépôt ; inscription Eureka ; route dynamique `/assistant-service/**` ; Swagger accessible par la passerelle. *Différences* : dépendances Spring AI (Gemini, client MCP) au lieu de gRPC, OpenFeign et Lombok ; clé en variable d'environnement ; aucune logique métier ni stockage ; dépendance à Internet. Deux instances derrière la passerelle sont possibles, mais la mémoire de conversation (en RAM) serait propre à chaque instance : selon l'instance qui répond, le LLM « oublie » la conversation. Solution : un `ChatMemoryRepository` JDBC partagé.
5. **Trois leviers.** *Prompt système* : trop strict, il refuse à tort (`JE NE SAIS PAS.` à « Bonjour » et à « racine de 9 », observé) ; trop permissif, le LLM calcule lui-même (D.4). *Description des outils* : trompeuse ou vide, le mauvais outil est choisi ou aucun. *Température* : trop haute, les réponses varient et les arguments d'outil peuvent être mal choisis ; basse, elle réduit ces écarts sans les supprimer.
6. **Erreurs impossibles** : un calcul faux, un résultat inventé enregistré, le contournement de la limite `calcul.max-operande`, une numérotation incorrecte (ces points sont faits par les microservices). **Erreurs possibles** : mal comprendre la question, choisir le mauvais outil ou le mauvais opérateur, inverser `a` et `b`, ne pas appeler l'outil, refuser à tort, reformuler ou tronquer la réponse (observé).
7. **Structure.** `assistant-service` appelle `calcul-service` et `historique-service` en MCP (JSON-RPC sur HTTP, URL de `assistant-service.properties`, puis via la passerelle) ; `historique-service` appelle `calcul-service` en gRPC (adresse fournie par Eureka). L'agent n'a besoin ni d'OpenFeign ni de gRPC car il ne parle que MCP : les services lui exposent leurs méthodes comme outils. Une question qui enregistre une opération traverse **4 protocoles** : HTTP/REST (client → passerelle → agent), HTTPS vers Gemini, MCP et gRPC (plus HTTP vers Eureka).
8. **Clé GEMINI_API_KEY.** Si elle était dans `application.properties` et poussée sur GitHub : (1) n'importe qui pourrait l'utiliser et consommer le quota du compte ; (2) elle resterait dans l'historique Git même après suppression du fichier, et doit alors être révoquée. En production, Config Server chiffre les valeurs (`{cipher}...`) ou on utilise Vault / un gestionnaire de secrets. On ne l'a pas mise dans `calculatrice-config-repo` parce que ce dépôt est lisible par quiconque atteint config-service ou la passerelle (`/assistant-service/default` affiche les propriétés) et qu'il est rendu avec le projet.
9. **Ajouter un canal (Telegram, Discord, interface web).** `CalculatriceAgent.repondre(conversationId, question)` ne dépend d'aucun canal : chaque canal est un adaptateur (contrôleur, webhook) qui appelle cette méthode, avec par exemple l'identifiant du chat comme `conversationId`. Les outils MCP et les microservices ne savent pas d'où vient la question : rien d'autre ne change.
10. **Sans IntelliJ.** À la racine : `mvn clean package -DskipTests`. Puis un terminal par programme, dans l'ordre (les noms de jar sont à vérifier dans `target/`) :
```
java -jar eureka-service\target\eureka-service-0.0.1-SNAPSHOT.jar
java -jar config-service\target\config-service-0.0.1-SNAPSHOT.jar
java -jar calcul-service\target\calcul-service-0.0.1-SNAPSHOT.jar
java -jar calcul-service\target\calcul-service-0.0.1-SNAPSHOT.jar --server.port=8083 --spring.grpc.server.port=9093
java -jar historique-service\target\historique-service-0.0.1-SNAPSHOT.jar
$env:GEMINI_API_KEY="<votre clé>"      # PowerShell ; en cmd : set GEMINI_API_KEY=<votre clé>
java -jar assistant-service\target\assistant-service-0.0.1-SNAPSHOT.jar
java -jar gateway-service\target\gateway-service-0.0.1-SNAPSHOT.jar
```
11. **Propriétés ajoutées au dépôt de configuration :**

| Fichier | Propriété | Classement |
|---|---|---|
| calcul-service.properties, historique-service.properties | `spring.ai.mcp.server.name`, `version`, `type`, `annotation-scanner.enabled` | Redémarrage |
| idem | `spring.ai.mcp.server.protocol` (`STREAMABLE` puis `STATELESS`) | Redémarrage |
| assistant-service.properties | `spring.ai.google.genai.chat.model`, `chat.temperature` | Redémarrage |
| assistant-service.properties | `spring.ai.mcp.client.streamable-http.connections.*.url` et `.endpoint`, `client.type`, `toolcallback.enabled` | Redémarrage |
| assistant-service.properties | `logging.level.org.springframework.ai` (temporaire) | Simple `POST /actuator/refresh` |
| (aucun fichier du dépôt) | `spring.ai.google.genai.api-key` / `GEMINI_API_KEY` | **Ne doit jamais figurer dans le dépôt** (variable d'environnement) |

---

## 7. Historique du dépôt de configuration

```
a15af7d Serveurs MCP en mode STATELESS
5cc9871 Serveurs MCP via la passerelle (url + endpoint)
f507a5f Serveurs MCP via la passerelle
cf4b9ec Retour au niveau INFO
71d9f74 Traces DEBUG de Spring AI
c979bfe Modele Gemini : gemini-3.5-flash-lite
d17a1bf Configuration d'assistant-service
d3347a2 Serveur MCP d'historique-service
e218d5f Serveur MCP de calcul-service
```
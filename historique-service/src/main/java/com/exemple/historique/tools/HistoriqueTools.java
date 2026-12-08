package com.exemple.historique.tools;

import com.exemple.historique.client.CalculGrpcClient;
import com.exemple.historique.model.Operation;
import com.exemple.historique.service.OperationService;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.Collectors;

@Component
public class HistoriqueTools {

    private static final List<String> OPERATEURS =
            List.of("somme", "soustraction", "produit", "division");

    private final OperationService operationService;
    private final CalculGrpcClient calculGrpcClient;

    public HistoriqueTools(OperationService operationService, CalculGrpcClient calculGrpcClient) {
        this.operationService = operationService;
        this.calculGrpcClient = calculGrpcClient;
    }

    // Le module Gemini de Spring AI exige du JSON comme resultat d'outil :
    // chaque phrase est renvoyee dans un objet {"resultat":"..."}
    private static String json(String texte) {
        String t = texte.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
        return "{\"resultat\":\"" + t + "\"}";
    }

    @McpTool(name = "enregistrerOperation",
            description = "Enregistre une operation dans l'historique de la calculatrice : "
                    + "calcule le resultat puis le conserve avec un numero. "
                    + "Operateurs acceptes : somme, soustraction, produit, division.")
    public String enregistrerOperation(
            @McpToolParam(description = "Operateur : somme, soustraction, produit ou division",
                    required = true) String operateur,
            @McpToolParam(description = "Premier operande a", required = true) int a,
            @McpToolParam(description = "Second operande b", required = true) int b) {
        System.out.println("[historique-service] MCP enregistrerOperation " + operateur + " " + a + " " + b);
        if (!OPERATEURS.contains(operateur)) {
            return json("Echec : operateur inconnu : " + operateur);
        }
        try {
            double resultat = calculGrpcClient.calculer(operateur, a, b).getResultat();
            Operation op = operationService.ajouter(new Operation(0, operateur, a, b, resultat));
            return json("Operation n°" + op.getId() + " enregistree : " + operateur + " de "
                    + a + " et " + b + " = " + resultat);
        } catch (StatusRuntimeException e) {
            if (e.getStatus().getCode() == Status.Code.INVALID_ARGUMENT) {
                return json("Echec de l'enregistrement : " + e.getStatus().getDescription());
            }
            return json("Echec : calcul-service injoignable (gRPC " + e.getStatus().getCode() + ")");
        } catch (IllegalStateException e) {
            return json("Echec : " + e.getMessage());
        }
    }

    @McpTool(name = "listerOperations",
            description = "Liste toutes les operations enregistrees dans l'historique, avec leur numero")
    public String listerOperations() {
        System.out.println("[historique-service] MCP listerOperations");
        List<Operation> ops = operationService.lister();
        if (ops.isEmpty()) return json("L'historique est vide.");
        return json(ops.stream()
                .map(op -> "n°" + op.getId() + " : " + op.getOperateur() + " de " + op.getA()
                        + " et " + op.getB() + " = " + op.getResultat())
                .collect(Collectors.joining("\n")));
    }

    @McpTool(name = "lireOperation",
            description = "Retourne une operation de l'historique a partir de son numero (id)")
    public String lireOperation(
            @McpToolParam(description = "Numero (id) de l'operation", required = true) int id) {
        System.out.println("[historique-service] MCP lireOperation " + id);
        Operation op = operationService.lire(id);
        if (op == null) return json("Aucune operation ne porte le numero " + id);
        return json("Operation n°" + op.getId() + " : " + op.getOperateur() + " de " + op.getA()
                + " et " + op.getB() + " = " + op.getResultat());
    }
}
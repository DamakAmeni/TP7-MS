package com.exemple.calcul.tools;

import com.exemple.calcul.service.Calculatrice;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class CalculTools {

    private final Calculatrice calculService;
    private final Environment env;

    @Value("${server.port}")
    private int port;

    public CalculTools(Calculatrice calculService, Environment env) {
        this.calculService = calculService;
        this.env = env;
    }

    // Le module Gemini de Spring AI exige du JSON comme resultat d'outil :
    // une erreur est donc renvoyee sous la forme {"erreur":"..."}
    private static String erreurJson(String message) {
        String m = message.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
        return "{\"erreur\":\"" + m + "\"}";
    }

    // Retourne un JSON d'erreur, ou null si les operandes sont acceptes
    private String verifierLimite(int a, int b) {
        int max = env.getProperty("calcul.max-operande", Integer.class, Integer.MAX_VALUE);
        if (Math.abs(a) > max || Math.abs(b) > max) {
            return erreurJson("operande hors limite (max " + max + ")");
        }
        return null;
    }

    @McpTool(name = "somme",
            description = "Additionne deux nombres entiers a et b et retourne a + b")
    public String somme(
            @McpToolParam(description = "Premier nombre entier", required = true) int a,
            @McpToolParam(description = "Second nombre entier", required = true) int b) {
        System.out.println("[calcul-service:" + port + "] MCP somme " + a + "+" + b);
        String erreur = verifierLimite(a, b);
        if (erreur != null) return erreur;
        return String.valueOf(calculService.somme(a, b));
    }

    @McpTool(name = "soustraction", description = "Soustrait b de a et retourne a - b")
    public String soustraction(
            @McpToolParam(description = "Nombre de depart a", required = true) int a,
            @McpToolParam(description = "Nombre a retirer b", required = true) int b) {
        System.out.println("[calcul-service:" + port + "] MCP soustraction " + a + "-" + b);
        String erreur = verifierLimite(a, b);
        if (erreur != null) return erreur;
        return String.valueOf(calculService.soustraction(a, b));
    }

    @McpTool(name = "produit", description = "Multiplie deux nombres entiers et retourne a * b")
    public String produit(
            @McpToolParam(description = "Premier facteur a", required = true) int a,
            @McpToolParam(description = "Second facteur b", required = true) int b) {
        System.out.println("[calcul-service:" + port + "] MCP produit " + a + "*" + b);
        String erreur = verifierLimite(a, b);
        if (erreur != null) return erreur;
        return String.valueOf(calculService.produit(a, b));
    }

    @McpTool(name = "division",
            description = "Divise a par b et retourne le quotient decimal a / b. Si b vaut 0, "
                    + "retourne un objet JSON avec une cle erreur.")
    public String division(
            @McpToolParam(description = "Dividende a", required = true) int a,
            @McpToolParam(description = "Diviseur b, different de 0", required = true) int b) {
        System.out.println("[calcul-service:" + port + "] MCP division " + a + "/" + b);
        String erreur = verifierLimite(a, b);
        if (erreur != null) return erreur;
        try {
            return String.valueOf(calculService.division(a, b));
        } catch (ArithmeticException e) {
            return erreurJson(e.getMessage());
        }
    }
}
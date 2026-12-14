package com.prosup.proinsight.service.laudo;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Traduz o rótulo de classificação (código técnico ou texto legível) em uma
 * cor semântica estável para o laudo. As cores seguem o blueprint A4 e são
 * sempre acompanhadas de rótulo textual para permanecerem legíveis em P&B.
 */
public final class ClassificacaoPalette {

    public static final String EXCELENTE = "#059669";
    public static final String BOM = "#10b981";
    public static final String ATENCAO = "#f59e0b";
    public static final String RISCO = "#dc2626";
    public static final String BAIXO = "#3b82f6";
    public static final String NEUTRO = "#64748b";

    private static final Set<String> VERDE_ESCURO = Set.of(
        "EXCELENTE", "OTIMO", "MUITO_BOM", "ATLETA", "ACIMA_DA_MEDIA"
    );
    private static final Set<String> VERDE = Set.of(
        "BOM", "NORMAL", "EUTROFICO", "ADEQUADO", "SAUDAVEL"
    );
    private static final Set<String> AMBAR = Set.of(
        "MEDIO", "SOBREPESO", "OBESIDADE_I", "ATENCAO", "LIMITROFE",
        "ABAIXO_DA_MEDIA", "ABAIXO_DO_PERCENTIL_5", "PERCENTIL_5"
    );
    private static final Set<String> VERMELHO = Set.of(
        "MUITO_RUIM", "RUIM", "OBESIDADE_II", "OBESIDADE_III", "ELEVADO",
        "ALTO", "RISCO", "MUITO_ELEVADO"
    );
    private static final Set<String> AZUL = Set.of(
        "BAIXO", "ABAIXO_DO_PESO", "MAGREZA", "MUITO_BAIXO"
    );

    private static final Map<String, String> DIRETO = Map.of(
        "EXCELENTE", EXCELENTE,
        "BOM", BOM,
        "MEDIO", ATENCAO,
        "RUIM", RISCO,
        "MUITO_RUIM", RISCO
    );

    private ClassificacaoPalette() {
    }

    public static String cor(String classificacao) {
        String chave = chave(classificacao);
        if (chave == null) {
            return NEUTRO;
        }
        if (DIRETO.containsKey(chave)) {
            return DIRETO.get(chave);
        }
        if (VERDE_ESCURO.contains(chave)) {
            return EXCELENTE;
        }
        if (VERDE.contains(chave)) {
            return BOM;
        }
        if (AMBAR.contains(chave)) {
            return ATENCAO;
        }
        if (VERMELHO.contains(chave)) {
            return RISCO;
        }
        if (AZUL.contains(chave)) {
            return BAIXO;
        }
        return NEUTRO;
    }

    public static String texto(String cor) {
        return ATENCAO.equals(cor) ? "#0f172a" : "#ffffff";
    }

    static String chave(String valor) {
        if (valor == null || valor.isBlank()) {
            return null;
        }
        String semAcento = Normalizer.normalize(valor, Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "");
        return semAcento.toUpperCase(Locale.ROOT)
            .replaceAll("[^A-Z0-9]+", "_")
            .replaceAll("^_+|_+$", "");
    }
}

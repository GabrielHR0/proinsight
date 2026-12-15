package com.prosup.proinsight.service.laudo;

import com.prosup.proinsight.domain.enums.Sexo;
import org.springframework.stereotype.Component;

/**
 * Desenha a silhueta anatômica vetorial (frente e costas) usada no laudo A4.
 * Traço fino e preenchimento neutro, conforme o blueprint visual.
 */
@Component
public class SilhouetteRenderer {

    private static final String STROKE = "#94a3b8";
    private static final String FILL = "#f1f5f9";

    public String frente(Sexo sexo) {
        return svg("Silhueta frontal", corpo(sexo), "");
    }

    public String costas(Sexo sexo) {
        String detalhes = """
            <path d="M80 58 L80 138" stroke="#cbd5e1" stroke-width="1" stroke-dasharray="3 4"/>
            <path d="M66 64 L72 80 M94 64 L88 80" stroke="#cbd5e1" stroke-width="1"/>
            """;
        return svg("Silhueta dorsal", corpo(sexo), detalhes);
    }

    private static String svg(String rotulo, String corpo, String detalhes) {
        return ("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 160 280\" "
            + "width=\"50\" height=\"88\" role=\"img\" aria-label=\"" + rotulo + "\">"
            + "<circle cx=\"80\" cy=\"23\" r=\"13\" fill=\"" + FILL + "\" stroke=\"" + STROKE
            + "\" stroke-width=\"1\"/>"
            + "<path d=\"" + corpo + "\" fill=\"" + FILL + "\" stroke=\"" + STROKE
            + "\" stroke-width=\"1\" stroke-linejoin=\"round\" stroke-linecap=\"round\"/>"
            + detalhes
            + "</svg>");
    }

    private static String corpo(Sexo sexo) {
        return sexo == Sexo.FEMININO ? corpoFeminino() : corpoMasculino();
    }

    private static String corpoMasculino() {
        return """
            M 73 36 L 52 50 L 44 64 L 40 96 L 38 140 L 36 150 L 46 152 L 48 138 L 54 100 \
            L 58 82 L 62 108 L 60 134 L 56 168 L 60 204 L 62 248 L 58 260 L 76 262 \
            L 74 248 L 72 206 L 76 168 L 80 150 L 84 168 L 88 206 L 86 248 L 84 262 \
            L 102 260 L 98 248 L 100 204 L 104 168 L 100 134 L 98 108 L 102 82 \
            L 106 100 L 112 138 L 114 152 L 124 150 L 122 140 L 120 96 L 116 64 \
            L 108 50 L 87 36 Z
            """.replaceAll("\\s+", " ").trim();
    }

    private static String corpoFeminino() {
        return """
            M 74 36 L 58 50 L 50 64 L 46 96 L 44 140 L 42 150 L 52 152 L 54 138 \
            L 60 100 L 62 82 L 64 86 L 60 108 L 58 132 L 53 168 L 57 204 \
            L 59 248 L 55 260 L 74 262 L 72 248 L 70 206 L 75 168 L 80 150 \
            L 85 168 L 90 206 L 88 248 L 86 262 L 105 260 L 101 248 L 103 204 \
            L 107 168 L 102 132 L 100 108 L 96 86 L 98 82 L 100 100 L 106 138 \
            L 108 152 L 118 150 L 116 140 L 114 96 L 110 64 L 102 50 L 86 36 Z
            """.replaceAll("\\s+", " ").trim();
    }
}


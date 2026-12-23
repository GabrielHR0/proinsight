package com.prosup.proinsight.service.laudo;

import com.prosup.proinsight.api.dto.response.LaudoPdfData;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Gera SVGs inline para o laudo server-side. O OpenHTMLToPDF não executa
 * JavaScript, então os gráficos são construídos vetorialmente aqui e injetados
 * no template já prontos para a impressão.
 */
@Component
public class SvgChartRenderer {

    private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");
    private static final int LARGURA_REGUA = 1000;
    private static final int ALTURA_REGUA = 112;
    private static final double REGUA_INSET = 24;
    private static final double REGUA_LARGURA = LARGURA_REGUA - 2 * REGUA_INSET;
    private static final int LARGURA_GRAFICO = 1000;
    private static final int ALTURA_GRAFICO = 310;

    public record Ponto(int tempoSegundos, int bpm) {
    }

    public String regua(LaudoPdfData.Referencia referencia) {
        if (referencia == null || referencia.faixas() == null || referencia.faixas().isEmpty()) {
            return null;
        }
        double min = referencia.min() != null ? referencia.min() : 0.0;
        double max = referencia.max() != null ? referencia.max() : min + 1.0;
        if (!Double.isFinite(min) || !Double.isFinite(max) || max <= min) {
            max = min + 1.0;
        }

        StringBuilder svg = new StringBuilder(2048);
        svg.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"690\" height=\"78\" viewBox=\"0 0 ")
            .append(LARGURA_REGUA).append(' ').append(ALTURA_REGUA)
            .append("\" font-family=\"Helvetica, Arial, sans-serif\">");

        double larguraBarra = REGUA_LARGURA;
        double alturaBarra = 30;
        double yBarra = 32;
        for (LaudoPdfData.Faixa faixa : referencia.faixas()) {
            Double faixaMin = faixa.min();
            Double faixaMax = faixa.max();
            if (faixaMin == null || faixaMax == null || faixaMax <= faixaMin) {
                continue;
            }
            double x1 = escala(faixaMin, min, max, larguraBarra);
            double x2 = escala(faixaMax, min, max, larguraBarra);
            double largura = Math.max(0, x2 - x1);
            if (largura <= 0) {
                continue;
            }
            String cor = faixa.cor() != null ? faixa.cor() : ClassificacaoPalette.NEUTRO;
            svg.append("<rect x=\"").append(n(x1)).append("\" y=\"").append(n(yBarra))
                .append("\" width=\"").append(n(largura)).append("\" height=\"").append(n(alturaBarra))
                .append("\" fill=\"").append(cor).append("\" stroke=\"#ffffff\" stroke-width=\"1.5\"/>");
            if (largura >= 34) {
                double fonte = largura < 64 ? 13 : 15;
                svg.append("<text x=\"").append(n(x1 + largura / 2)).append("\" y=\"").append(n(yBarra + 20))
                    .append("\" text-anchor=\"middle\" font-size=\"").append(n(fonte))
                    .append("\" font-weight=\"bold\" fill=\"").append(ClassificacaoPalette.texto(cor)).append("\">")
                    .append(esc(faixa.rotulo())).append("</text>");
            }
            if (faixa.atual()) {
                svg.append("<rect x=\"").append(n(x1 + 1)).append("\" y=\"").append(n(yBarra + 1))
                    .append("\" width=\"").append(n(Math.max(0, largura - 2))).append("\" height=\"")
                    .append(n(alturaBarra - 2))
                    .append("\" fill=\"none\" stroke=\"#0B1F1A\" stroke-width=\"2.5\"/>");
            }
        }

        svg.append("<rect x=\"").append(n(REGUA_INSET)).append("\" y=\"").append(n(yBarra))
            .append("\" width=\"").append(n(larguraBarra)).append("\" height=\"").append(n(alturaBarra))
            .append("\" fill=\"none\" stroke=\"#B7C7C1\" stroke-width=\"0.8\"/>");

        Set<Double> limites = new LinkedHashSet<>();
        limites.add(min);
        for (LaudoPdfData.Faixa faixa : referencia.faixas()) {
            if (faixa.max() != null) {
                limites.add(faixa.max());
            }
        }
        for (Double limite : limites) {
            if (limite < min || limite > max) {
                continue;
            }
            double x = escala(limite, min, max, larguraBarra);
            svg.append("<line x1=\"").append(n(x)).append("\" y1=\"").append(n(yBarra + alturaBarra))
                .append("\" x2=\"").append(n(x)).append("\" y2=\"").append(n(yBarra + alturaBarra + 4))
                .append("\" stroke=\"#657A72\" stroke-width=\"1\"/>");
            svg.append("<text x=\"").append(n(x)).append("\" y=\"").append(n(yBarra + alturaBarra + 18))
                .append("\" text-anchor=\"middle\" font-size=\"13\" fill=\"#657A72\">")
                .append(esc(formatarNumero(limite))).append("</text>");
        }

        if (referencia.marcador() != null && Double.isFinite(referencia.marcador())) {
            double marcador = Math.max(min, Math.min(max, referencia.marcador()));
            double x = escala(marcador, min, max, larguraBarra);
            svg.append("<line x1=\"").append(n(x)).append("\" y1=\"22\" x2=\"").append(n(x))
                .append("\" y2=\"").append(n(yBarra + alturaBarra))
                .append("\" stroke=\"#0B1F1A\" stroke-width=\"1.5\"/>");
            svg.append("<polygon points=\"").append(n(x)).append(",34 ").append(n(x - 6)).append(",24 ")
                .append(n(x + 6)).append(",24\" fill=\"#0B1F1A\"/>");
            svg.append("<text x=\"").append(n(x)).append("\" y=\"17\" text-anchor=\"middle\" ")
                .append("font-size=\"17\" font-weight=\"bold\" fill=\"#0B1F1A\">")
                .append(esc(formatarNumero(marcador))).append(' ')
                .append(esc(referencia.unidade())).append("</text>");
        }

        svg.append("</svg>");
        return svg.toString();
    }

    public String linhaFc(List<Ponto> pontosBrutos) {
        if (pontosBrutos == null) {
            return null;
        }
        List<Ponto> pontos = pontosBrutos.stream()
            .filter(ponto -> ponto != null && ponto.bpm() > 0 && ponto.tempoSegundos() >= 0)
            .sorted(Comparator.comparingInt(Ponto::tempoSegundos))
            .toList();
        if (pontos.size() < 2) {
            return null;
        }

        int maxTempo = Math.max(60, pontos.get(pontos.size() - 1).tempoSegundos());
        int minBpm = pontos.stream().mapToInt(Ponto::bpm).min().orElse(60);
        int maxBpm = pontos.stream().mapToInt(Ponto::bpm).max().orElse(180);
        int yMin = Math.max(0, minBpm - 10);
        int yMax = maxBpm + 10;
        if (yMax - yMin < 20) {
            yMax = yMin + 20;
        }

        double margemEsquerda = 86;
        double margemDireita = 24;
        double margemTopo = 34;
        double margemBase = 54;
        double larguraPlot = LARGURA_GRAFICO - margemEsquerda - margemDireita;
        double alturaPlot = ALTURA_GRAFICO - margemTopo - margemBase;

        StringBuilder svg = new StringBuilder(4096);
        svg.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"690\" height=\"214\" viewBox=\"0 0 ")
            .append(LARGURA_GRAFICO).append(' ').append(ALTURA_GRAFICO)
            .append("\" font-family=\"Helvetica, Arial, sans-serif\">");

        int passoY = passoBpm(yMax - yMin);
        int inicioY = (int) (Math.ceil(yMin / (double) passoY) * passoY);
        for (int valor = inicioY; valor <= yMax; valor += passoY) {
            double y = mapearY(valor, yMin, yMax, margemTopo, alturaPlot);
            svg.append("<line x1=\"").append(n(margemEsquerda)).append("\" y1=\"").append(n(y))
                .append("\" x2=\"").append(n(LARGURA_GRAFICO - margemDireita)).append("\" y2=\"").append(n(y))
                .append("\" stroke=\"#E1EAE6\" stroke-width=\"1\" stroke-dasharray=\"4 6\"/>");
            svg.append("<text x=\"").append(n(margemEsquerda - 12)).append("\" y=\"").append(n(y + 5))
                .append("\" text-anchor=\"end\" font-size=\"15\" fill=\"#657A72\">")
                .append(valor).append("</text>");
        }

        int passoX = passoTempo(maxTempo);
        for (int tempo = 0; tempo <= maxTempo; tempo += passoX) {
            double x = mapearX(tempo, maxTempo, margemEsquerda, larguraPlot);
            svg.append("<text x=\"").append(n(x)).append("\" y=\"").append(n(ALTURA_GRAFICO - 22))
                .append("\" text-anchor=\"middle\" font-size=\"15\" fill=\"#657A72\">")
                .append(esc(formatarTempo(tempo))).append("</text>");
        }

        svg.append("<line x1=\"").append(n(margemEsquerda)).append("\" y1=\"").append(n(margemTopo + alturaPlot))
            .append("\" x2=\"").append(n(LARGURA_GRAFICO - margemDireita)).append("\" y2=\"")
            .append(n(margemTopo + alturaPlot)).append("\" stroke=\"#B7C7C1\" stroke-width=\"1\"/>");
        svg.append("<line x1=\"").append(n(margemEsquerda)).append("\" y1=\"").append(n(margemTopo))
            .append("\" x2=\"").append(n(margemEsquerda)).append("\" y2=\"")
            .append(n(margemTopo + alturaPlot)).append("\" stroke=\"#B7C7C1\" stroke-width=\"1\"/>");

        StringBuilder pontosLinha = new StringBuilder();
        double baseY = margemTopo + alturaPlot;
        double primeiroX = mapearX(pontos.get(0).tempoSegundos(), maxTempo, margemEsquerda, larguraPlot);
        StringBuilder area = new StringBuilder("M ").append(n(primeiroX)).append(' ').append(n(baseY));
        for (Ponto ponto : pontos) {
            double x = mapearX(ponto.tempoSegundos(), maxTempo, margemEsquerda, larguraPlot);
            double y = mapearY(ponto.bpm(), yMin, yMax, margemTopo, alturaPlot);
            area.append(" L ").append(n(x)).append(' ').append(n(y));
            pontosLinha.append(n(x)).append(',').append(n(y)).append(' ');
        }
        double ultimoX = mapearX(pontos.get(pontos.size() - 1).tempoSegundos(), maxTempo, margemEsquerda, larguraPlot);
        area.append(" L ").append(n(ultimoX)).append(' ').append(n(baseY)).append(" Z");

        svg.append("<path d=\"").append(area).append("\" fill=\"#047857\" fill-opacity=\"0.10\"/>");
        svg.append("<polyline points=\"").append(pontosLinha.toString().trim())
            .append("\" fill=\"none\" stroke=\"#047857\" stroke-width=\"3\" stroke-linejoin=\"round\" stroke-linecap=\"round\"/>");

        for (Ponto ponto : pontos) {
            double x = mapearX(ponto.tempoSegundos(), maxTempo, margemEsquerda, larguraPlot);
            double y = mapearY(ponto.bpm(), yMin, yMax, margemTopo, alturaPlot);
            svg.append("<circle cx=\"").append(n(x)).append("\" cy=\"").append(n(y))
                .append("\" r=\"4\" fill=\"#047857\" stroke=\"#ffffff\" stroke-width=\"1.2\"/>");
        }

        Ponto ultimo = pontos.get(pontos.size() - 1);
        double ultimoY = mapearY(ultimo.bpm(), yMin, yMax, margemTopo, alturaPlot);
        boolean ancorarFim = ultimoX > LARGURA_GRAFICO - 110;
        double textoX = ancorarFim ? ultimoX - 8 : ultimoX + 8;
        svg.append("<text x=\"").append(n(textoX)).append("\" y=\"").append(n(ultimoY - 12))
            .append("\" text-anchor=\"").append(ancorarFim ? "end" : "start")
            .append("\" font-size=\"16\" font-weight=\"bold\" fill=\"#0B1F1A\">")
            .append(ultimo.bpm()).append(" bpm</text>");

        svg.append("</svg>");
        return svg.toString();
    }

    public String barrasPercentil(List<LaudoPdfData.Teste> testesBrutos) {
        if (testesBrutos == null || testesBrutos.isEmpty()) {
            return null;
        }
        List<LaudoPdfData.Teste> testes = testesBrutos.stream()
            .filter(java.util.Objects::nonNull)
            .toList();
        if (testes.isEmpty() || testes.stream().noneMatch(teste -> teste.percentil() != null)) {
            return null;
        }

        int larguraPlot = 560;
        int xPlot = 320;
        int xValor = 900;
        int alturaLinha = 32;
        int yInicio = 18;
        int altura = yInicio + testes.size() * alturaLinha + 28;

        StringBuilder svg = new StringBuilder(4096);
        svg.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"690\" height=\"")
            .append(n(690.0 * altura / LARGURA_GRAFICO))
            .append("\" viewBox=\"0 0 ").append(LARGURA_GRAFICO).append(' ').append(altura)
            .append("\" role=\"img\" aria-label=\"Gráfico de percentis por teste funcional\"")
            .append(" font-family=\"Helvetica, Arial, sans-serif\">");
        svg.append("<title>Percentis por teste funcional</title>");
        svg.append("<rect x=\"0\" y=\"0\" width=\"").append(LARGURA_GRAFICO).append("\" height=\"")
            .append(altura).append("\" fill=\"#ffffff\"/>");

        int yEixo = yInicio + testes.size() * alturaLinha + 2;
        for (int tick = 0; tick <= 100; tick += 25) {
            double x = xPlot + larguraPlot * (tick / 100.0);
            svg.append("<line x1=\"").append(n(x)).append("\" y1=\"").append(yInicio - 4)
                .append("\" x2=\"").append(n(x)).append("\" y2=\"").append(yEixo)
                .append("\" stroke=\"#E1EAE6\" stroke-width=\"1\" stroke-dasharray=\"4 6\"/>");
            svg.append("<text x=\"").append(n(x)).append("\" y=\"").append(yEixo + 18)
                .append("\" text-anchor=\"middle\" font-size=\"13\" fill=\"#657A72\">")
                .append(tick).append("</text>");
        }
        svg.append("<text x=\"").append(xPlot - 16).append("\" y=\"").append(yEixo + 18)
            .append("\" text-anchor=\"end\" font-size=\"13\" fill=\"#657A72\">percentil</text>");

        int indice = 0;
        for (LaudoPdfData.Teste teste : testes) {
            int y = yInicio + indice * alturaLinha;
            double yBarra = y + 5;
            String rotulo = teste.apelido() != null && !teste.apelido().isBlank()
                ? teste.apelido()
                : teste.nome();
            String cor = teste.cor() != null && !teste.cor().isBlank()
                ? teste.cor()
                : ClassificacaoPalette.NEUTRO;

            svg.append("<text x=\"0\" y=\"").append(n(yBarra + 14))
                .append("\" font-size=\"15\" fill=\"#243A34\">")
                .append(esc(rotulo)).append("</text>");
            svg.append("<rect x=\"").append(xPlot).append("\" y=\"").append(n(yBarra))
                .append("\" width=\"").append(larguraPlot).append("\" height=\"18\" rx=\"4\" fill=\"#EDF3F0\"/>");
            if (teste.percentil() != null) {
                int percentil = Math.max(0, Math.min(100, teste.percentil()));
                double largura = Math.max(percentil > 0 ? 4 : 0, larguraPlot * (percentil / 100.0));
                if (largura > 0) {
                    svg.append("<rect x=\"").append(xPlot).append("\" y=\"").append(n(yBarra))
                        .append("\" width=\"").append(n(largura))
                        .append("\" height=\"18\" rx=\"4\" fill=\"").append(cor).append("\"/>");
                }
                svg.append("<text x=\"").append(xValor).append("\" y=\"").append(n(yBarra + 14))
                    .append("\" font-size=\"15\" font-weight=\"bold\" fill=\"#0B1F1A\">P")
                    .append(percentil).append("</text>");
            } else {
                svg.append("<text x=\"").append(xPlot).append("\" y=\"").append(n(yBarra + 14))
                    .append("\" font-size=\"14\" font-weight=\"bold\" fill=\"").append(cor).append("\">")
                    .append("Abaixo do P5</text>");
            }
            indice++;
        }

        svg.append("<line x1=\"").append(xPlot).append("\" y1=\"").append(yEixo)
            .append("\" x2=\"").append(xPlot + larguraPlot).append("\" y2=\"").append(yEixo)
            .append("\" stroke=\"#B7C7C1\" stroke-width=\"1\"/>");
        svg.append("</svg>");
        return svg.toString();
    }

    public String donutComposicao(Double percentualMagra, Double percentualGorda) {
        Double magra = percentualMagra;
        Double gorda = percentualGorda;
        if (magra == null && gorda == null) {
            return null;
        }
        if (magra == null) {
            magra = 100.0 - gorda;
        }
        if (gorda == null) {
            gorda = 100.0 - magra;
        }
        double soma = Math.max(0.0, magra) + Math.max(0.0, gorda);
        if (soma <= 0.0) {
            return null;
        }
        double fracaoMagra = Math.max(0.0, magra) / soma;
        double fracaoGorda = Math.max(0.0, gorda) / soma;

        int viewBox = 320;
        double centro = viewBox / 2.0;
        double raio = 122.0;
        double espessura = 44.0;

        StringBuilder svg = new StringBuilder(2048);
        svg.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"132\" height=\"132\" viewBox=\"0 0 ")
            .append(viewBox).append(' ').append(viewBox)
            .append("\" role=\"img\" aria-label=\"Composição corporal: ")
            .append(esc(formatarPercentual(magra))).append(" de massa magra e ")
            .append(esc(formatarPercentual(gorda))).append(" de massa gorda\"")
            .append(" font-family=\"Helvetica, Arial, sans-serif\">");
        svg.append("<title>Composição corporal</title>");
        svg.append("<circle cx=\"").append(n(centro)).append("\" cy=\"").append(n(centro))
            .append("\" r=\"").append(n(raio)).append("\" fill=\"none\" stroke=\"#EAF1EE\" stroke-width=\"")
            .append(n(espessura)).append("\"/>");
        if (fracaoMagra > 0 && fracaoGorda > 0) {
            double anguloMagra = 360.0 * fracaoMagra;
            svg.append(arcoDonut(centro, raio, 0.0, anguloMagra, "#047857", espessura));
            svg.append(arcoDonut(centro, raio, anguloMagra, 360.0, "#C58A2D", espessura));
        } else if (fracaoMagra > 0) {
            svg.append("<circle cx=\"").append(n(centro)).append("\" cy=\"").append(n(centro))
                .append("\" r=\"").append(n(raio)).append("\" fill=\"none\" stroke=\"#047857\" stroke-width=\"")
                .append(n(espessura)).append("\"/>");
        } else {
            svg.append("<circle cx=\"").append(n(centro)).append("\" cy=\"").append(n(centro))
                .append("\" r=\"").append(n(raio)).append("\" fill=\"none\" stroke=\"#C58A2D\" stroke-width=\"")
                .append(n(espessura)).append("\"/>");
        }
        svg.append("<text x=\"").append(n(centro)).append("\" y=\"168\" text-anchor=\"middle\" ")
            .append("font-size=\"52\" font-weight=\"bold\" fill=\"#0B1F1A\">")
            .append(esc(formatarPercentual(magra))).append("</text>");
        svg.append("<text x=\"").append(n(centro)).append("\" y=\"198\" text-anchor=\"middle\" ")
            .append("font-size=\"17\" font-weight=\"bold\" letter-spacing=\"0.6\" fill=\"#657A72\">")
            .append("MASSA MAGRA</text>");
        svg.append("</svg>");
        return svg.toString();
    }

    private static String arcoDonut(double centro, double raio, double inicioGraus, double fimGraus,
                                    String cor, double espessura) {
        double inicio = Math.toRadians(inicioGraus - 90.0);
        double fim = Math.toRadians(fimGraus - 90.0);
        double x1 = centro + raio * Math.cos(inicio);
        double y1 = centro + raio * Math.sin(inicio);
        double x2 = centro + raio * Math.cos(fim);
        double y2 = centro + raio * Math.sin(fim);
        int grandeArco = (fimGraus - inicioGraus) > 180.0 ? 1 : 0;
        return "<path d=\"M " + n(x1) + ' ' + n(y1) + " A " + n(raio) + ' ' + n(raio)
            + " 0 " + grandeArco + " 1 " + n(x2) + ' ' + n(y2)
            + "\" fill=\"none\" stroke=\"" + cor + "\" stroke-width=\"" + n(espessura)
            + "\" stroke-linecap=\"butt\"/>";
    }

    private static String formatarPercentual(Double valor) {
        if (valor == null) {
            return "";
        }
        if (Math.abs(valor - Math.rint(valor)) < 0.05) {
            return String.format(PT_BR, "%.0f%%", valor);
        }
        return String.format(PT_BR, "%.1f%%", valor);
    }

    private static double escala(double valor, double min, double max, double largura) {
        return REGUA_INSET + (valor - min) / (max - min) * largura;
    }

    private static double mapearX(int tempo, int maxTempo, double margemEsquerda, double larguraPlot) {
        return margemEsquerda + (tempo / (double) maxTempo) * larguraPlot;
    }

    private static double mapearY(int valor, int min, int max, double margemTopo, double alturaPlot) {
        return margemTopo + (max - valor) / (double) (max - min) * alturaPlot;
    }

    private static int passoBpm(int intervalo) {
        int[] candidatos = {10, 20, 25, 30, 40, 50, 100};
        for (int candidato : candidatos) {
            if (intervalo / candidato <= 6) {
                return candidato;
            }
        }
        return 100;
    }

    private static int passoTempo(int maxTempo) {
        int[] candidatos = {60, 120, 180, 240, 300, 360, 600, 900, 1200, 1800};
        for (int candidato : candidatos) {
            if (maxTempo / candidato <= 5) {
                return candidato;
            }
        }
        return 1800;
    }

    private static String formatarTempo(int segundos) {
        int minutos = segundos / 60;
        int resto = segundos % 60;
        return String.format(Locale.ROOT, "%02d:%02d", minutos, resto);
    }

    private static String formatarNumero(Double valor) {
        if (valor == null) {
            return "";
        }
        if (Math.abs(valor - Math.rint(valor)) < 0.001) {
            return String.format(PT_BR, "%,.0f", valor);
        }
        return String.format(PT_BR, "%,.1f", valor);
    }

    private static String n(double valor) {
        return String.format(Locale.US, "%.2f", valor);
    }

    private static String esc(String texto) {
        if (texto == null) {
            return "";
        }
        return texto
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;");
    }
}

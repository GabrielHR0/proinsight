package com.prosup.proinsight.service.laudo;

import com.prosup.proinsight.api.dto.response.LaudoPdfData;
import com.prosup.proinsight.api.dto.response.NivelReferenciaResponse;
import com.prosup.proinsight.api.dto.response.ReferenciaClassificacaoResponse;
import com.prosup.proinsight.domain.enums.Sexo;
import com.prosup.proinsight.domain.model.ClassificacaoLegivel;
import com.prosup.proinsight.domain.model.composite.Component;
import com.prosup.proinsight.domain.model.composite.Composite;
import com.prosup.proinsight.domain.model.composite.classes.NivelImc;
import com.prosup.proinsight.domain.model.composite.classes.NivelVo2Max;
import com.prosup.proinsight.domain.model.composite.tabelas.TabelaIdade;
import com.prosup.proinsight.domain.model.composite.tabelas.TabelaSexo;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

final class LaudoReferenciaTableBuilder {

    private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");
    private static final String CABECALHO_IDADE = "Idade";
    private static final String CABECALHO_CLASSIFICACAO = "Classificação";
    private static final String CABECALHO_FAIXA_IMC = "Faixa (kg/m²)";

    private LaudoReferenciaTableBuilder() {
    }

    static LaudoPdfData.Tabela construir(Component raiz,
                                         Sexo sexo,
                                         Integer idade,
                                         ReferenciaClassificacaoResponse resolvida,
                                         List<LaudoPdfData.Faixa> faixas) {
        if (resolvida == null || faixas == null || faixas.isEmpty()) {
            return null;
        }
        LaudoPdfData.Faixa atual = faixas.stream()
            .filter(LaudoPdfData.Faixa::atual)
            .findFirst()
            .orElse(null);
        String rotuloAtual = atual != null ? atual.rotulo() : null;
        String corAtual = atual != null ? atual.cor() : null;

        if (raiz instanceof Composite composite) {
            List<NivelImc> niveisImc = filhos(composite, NivelImc.class);
            if (!niveisImc.isEmpty()) {
                return tabelaImc(niveisImc, rotuloAtual, corAtual);
            }
            if (sexo != null) {
                TabelaSexo tabelaSexo = filhos(composite, TabelaSexo.class).stream()
                    .filter(tabela -> tabela.getSexo() != null
                        && tabela.getSexo().name().equalsIgnoreCase(resolvida.sexo()))
                    .findFirst()
                    .orElse(null);
                if (tabelaSexo != null) {
                    LaudoPdfData.Tabela tabela = tabelaSexo(tabelaSexo, resolvida, rotuloAtual, corAtual);
                    if (tabela != null) {
                        return tabela;
                    }
                }
            }
        }

        if (resolvida.sexo() == null) {
            return tabelaPlanaResolvida(resolvida.niveis(), rotuloAtual, corAtual);
        }
        return tabelaFaixaUnica(resolvida, rotuloAtual, corAtual);
    }

    private static LaudoPdfData.Tabela tabelaSexo(TabelaSexo tabelaSexo,
                                                  ReferenciaClassificacaoResponse resolvida,
                                                  String rotuloAtual,
                                                  String corAtual) {
        List<TabelaIdade> faixasIdade = filhos(tabelaSexo, TabelaIdade.class).stream()
            .sorted(Comparator.comparing(TabelaIdade::getIdadeMin,
                    Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(TabelaIdade::getIdadeMax,
                    Comparator.nullsFirst(Comparator.naturalOrder())))
            .toList();
        if (faixasIdade.isEmpty()) {
            return null;
        }

        List<List<NivelTabela>> niveisPorFaixa = new ArrayList<>();
        Map<String, String> colunasPorCodigo = new LinkedHashMap<>();
        for (TabelaIdade faixa : faixasIdade) {
            List<NivelTabela> niveis = niveis(faixa);
            niveisPorFaixa.add(niveis);
            for (NivelTabela nivel : niveis) {
                colunasPorCodigo.putIfAbsent(nivel.classificacao(), nivel.rotulo());
            }
        }
        if (colunasPorCodigo.isEmpty()) {
            return null;
        }

        List<String> colunas = new ArrayList<>();
        colunas.add(CABECALHO_IDADE);
        colunas.addAll(colunasPorCodigo.values());

        List<LaudoPdfData.Linha> linhas = new ArrayList<>();
        for (int i = 0; i < faixasIdade.size(); i++) {
            TabelaIdade faixa = faixasIdade.get(i);
            boolean linhaAtual = Objects.equals(faixa.getIdadeMin(), resolvida.idadeMin())
                && Objects.equals(faixa.getIdadeMax(), resolvida.idadeMax());
            Map<String, NivelTabela> porCodigo = new LinkedHashMap<>();
            for (NivelTabela nivel : niveisPorFaixa.get(i)) {
                porCodigo.put(nivel.classificacao(), nivel);
            }
            List<LaudoPdfData.Celula> celulas = new ArrayList<>();
            celulas.add(new LaudoPdfData.Celula(rotuloIdade(faixa)));
            for (String codigo : colunasPorCodigo.keySet()) {
                NivelTabela nivel = porCodigo.get(codigo);
                if (nivel == null) {
                    celulas.add(new LaudoPdfData.Celula("-"));
                } else {
                    boolean celulaAtual = linhaAtual && Objects.equals(nivel.rotulo(), rotuloAtual);
                    celulas.add(celula(nivel, celulaAtual, corAtual));
                }
            }
            linhas.add(new LaudoPdfData.Linha(linhaAtual, List.copyOf(celulas)));
        }
        return new LaudoPdfData.Tabela(false, List.copyOf(colunas), List.copyOf(linhas));
    }

    private static LaudoPdfData.Tabela tabelaFaixaUnica(ReferenciaClassificacaoResponse resolvida,
                                                        String rotuloAtual,
                                                        String corAtual) {
        List<NivelTabela> niveis = niveis(resolvida.niveis());
        if (niveis.isEmpty()) {
            return null;
        }
        Map<String, String> colunasPorCodigo = new LinkedHashMap<>();
        for (NivelTabela nivel : niveis) {
            colunasPorCodigo.putIfAbsent(nivel.classificacao(), nivel.rotulo());
        }
        List<String> colunas = new ArrayList<>();
        colunas.add(CABECALHO_IDADE);
        colunas.addAll(colunasPorCodigo.values());

        List<LaudoPdfData.Celula> celulas = new ArrayList<>();
        celulas.add(new LaudoPdfData.Celula(rotuloIdade(resolvida.idadeMin(), resolvida.idadeMax())));
        Map<String, NivelTabela> porCodigo = new LinkedHashMap<>();
        for (NivelTabela nivel : niveis) {
            porCodigo.put(nivel.classificacao(), nivel);
        }
        for (String codigo : colunasPorCodigo.keySet()) {
            NivelTabela nivel = porCodigo.get(codigo);
            boolean celulaAtual = nivel != null && Objects.equals(nivel.rotulo(), rotuloAtual);
            celulas.add(nivel == null
                ? new LaudoPdfData.Celula("-")
                : celula(nivel, celulaAtual, corAtual));
        }
        return new LaudoPdfData.Tabela(
            false,
            List.copyOf(colunas),
            List.of(new LaudoPdfData.Linha(true, List.copyOf(celulas)))
        );
    }

    private static LaudoPdfData.Tabela tabelaImc(List<NivelImc> niveisImc,
                                                 String rotuloAtual,
                                                 String corAtual) {
        List<NivelTabela> niveis = niveisImc.stream()
            .map(nivel -> new NivelTabela(
                nivel.getClassificacao(),
                ClassificacaoLegivel.humanizar(nivel.getClassificacao()),
                nivel.getMin(),
                nivel.getMax(),
                nomeTipo(nivel.getTipoMin()),
                nomeTipo(nivel.getTipoMax())
            ))
            .filter(NivelTabela::valido)
            .sorted(Comparator.comparing(NivelTabela::min,
                Comparator.nullsFirst(Comparator.naturalOrder())))
            .toList();
        return tabelaPlana(niveis, rotuloAtual, corAtual);
    }

    private static LaudoPdfData.Tabela tabelaPlanaResolvida(List<NivelReferenciaResponse> niveisResolvidos,
                                                            String rotuloAtual,
                                                            String corAtual) {
        List<NivelTabela> niveis = niveis(niveisResolvidos);
        return tabelaPlana(niveis, rotuloAtual, corAtual);
    }

    private static LaudoPdfData.Tabela tabelaPlana(List<NivelTabela> niveis,
                                                   String rotuloAtual,
                                                   String corAtual) {
        if (niveis.isEmpty()) {
            return null;
        }
        List<String> colunas = List.of(CABECALHO_CLASSIFICACAO, CABECALHO_FAIXA_IMC);
        List<LaudoPdfData.Linha> linhas = new ArrayList<>();
        for (NivelTabela nivel : niveis) {
            boolean atual = Objects.equals(nivel.rotulo(), rotuloAtual);
            List<LaudoPdfData.Celula> celulas = List.of(
                celulaRotulo(nivel, atual, corAtual),
                new LaudoPdfData.Celula(formatarFaixa(nivel))
            );
            linhas.add(new LaudoPdfData.Linha(atual, celulas));
        }
        return new LaudoPdfData.Tabela(true, colunas, List.copyOf(linhas));
    }

    private static List<NivelTabela> niveis(Component faixa) {
        if (!(faixa instanceof Composite composite)) {
            return List.of();
        }
        List<NivelTabela> niveis = new ArrayList<>();
        for (Component filho : composite.getChildren()) {
            if (filho instanceof NivelVo2Max nivel) {
                NivelTabela item = new NivelTabela(
                    nivel.getClassificacao(),
                    ClassificacaoLegivel.humanizar(nivel.getClassificacao()),
                    nivel.getMin(),
                    nivel.getMax(),
                    nomeTipo(nivel.getTipoMin()),
                    nomeTipo(nivel.getTipoMax())
                );
                if (item.valido()) {
                    niveis.add(item);
                }
            } else if (filho instanceof NivelImc nivel) {
                NivelTabela item = new NivelTabela(
                    nivel.getClassificacao(),
                    ClassificacaoLegivel.humanizar(nivel.getClassificacao()),
                    nivel.getMin(),
                    nivel.getMax(),
                    nomeTipo(nivel.getTipoMin()),
                    nomeTipo(nivel.getTipoMax())
                );
                if (item.valido()) {
                    niveis.add(item);
                }
            }
        }
        niveis.sort(Comparator.comparing(NivelTabela::min,
            Comparator.nullsFirst(Comparator.naturalOrder())));
        return List.copyOf(niveis);
    }

    private static List<NivelTabela> niveis(List<NivelReferenciaResponse> niveisResolvidos) {
        if (niveisResolvidos == null) {
            return List.of();
        }
        return niveisResolvidos.stream()
            .filter(Objects::nonNull)
            .map(nivel -> new NivelTabela(
                nivel.classificacao(),
                nivel.classificacaoLegivel() != null
                    ? nivel.classificacaoLegivel()
                    : ClassificacaoLegivel.humanizar(nivel.classificacao()),
                nivel.min(),
                nivel.max(),
                nivel.tipoMin(),
                nivel.tipoMax()
            ))
            .filter(NivelTabela::valido)
            .sorted(Comparator.comparing(NivelTabela::min,
                Comparator.nullsFirst(Comparator.naturalOrder())))
            .toList();
    }

    private static LaudoPdfData.Celula celula(NivelTabela nivel,
                                              boolean atual,
                                              String corAtual) {
        if (!atual) {
            return new LaudoPdfData.Celula(formatarFaixa(nivel));
        }
        String cor = corAtual != null
            ? corAtual
            : ClassificacaoPalette.cor(nivel.classificacao());
        return new LaudoPdfData.Celula(
            formatarFaixa(nivel),
            true,
            cor,
            ClassificacaoPalette.texto(cor)
        );
    }

    private static LaudoPdfData.Celula celulaRotulo(NivelTabela nivel,
                                                     boolean atual,
                                                     String corAtual) {
        if (!atual) {
            return new LaudoPdfData.Celula(nivel.rotulo());
        }
        String cor = corAtual != null
            ? corAtual
            : ClassificacaoPalette.cor(nivel.classificacao());
        return new LaudoPdfData.Celula(
            nivel.rotulo(),
            true,
            cor,
            ClassificacaoPalette.texto(cor)
        );
    }

    private static String rotuloIdade(TabelaIdade faixa) {
        return rotuloIdade(faixa.getIdadeMin(), faixa.getIdadeMax());
    }

    private static String rotuloIdade(Integer idadeMin, Integer idadeMax) {
        if (idadeMin != null && idadeMax != null) {
            return idadeMin + "–" + idadeMax + " anos";
        }
        if (idadeMin != null) {
            return idadeMin + "+ anos";
        }
        if (idadeMax != null) {
            return "até " + idadeMax + " anos";
        }
        return "-";
    }

    private static String formatarFaixa(NivelTabela nivel) {
        if (nivel.min() != null && nivel.max() != null) {
            return formatarNumero(nivel.min()) + "–" + formatarNumero(nivel.max());
        }
        if (nivel.min() != null) {
            return (exclusivoMin(nivel.tipoMin()) ? "> " : "≥ ")
                + formatarNumero(nivel.min());
        }
        if (nivel.max() != null) {
            return (exclusivoMax(nivel.tipoMax()) ? "< " : "≤ ")
                + formatarNumero(nivel.max());
        }
        return "-";
    }

    private static boolean exclusivoMin(String tipo) {
        return "EXCLUSIVO".equalsIgnoreCase(tipo) || ">".equals(tipo);
    }

    private static boolean exclusivoMax(String tipo) {
        return "EXCLUSIVO".equalsIgnoreCase(tipo) || "<".equals(tipo);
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

    private static String nomeTipo(Enum<?> tipo) {
        return tipo != null ? tipo.name() : null;
    }

    private static <T extends Component> List<T> filhos(Composite composite, Class<T> tipo) {
        List<T> encontrados = new ArrayList<>();
        for (Component child : composite.getChildren()) {
            if (tipo.isInstance(child)) {
                encontrados.add(tipo.cast(child));
            }
        }
        return encontrados;
    }

    private record NivelTabela(
        String classificacao,
        String rotulo,
        Double min,
        Double max,
        String tipoMin,
        String tipoMax
    ) {
        boolean valido() {
            return classificacao != null && (min != null || max != null);
        }
    }
}

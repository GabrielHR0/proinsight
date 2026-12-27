package com.prosup.proinsight.service.laudo;

import com.prosup.proinsight.api.dto.response.LaudoPdfData;
import com.prosup.proinsight.api.dto.response.NivelReferenciaResponse;
import com.prosup.proinsight.api.dto.response.ReferenciaClassificacaoResponse;
import com.prosup.proinsight.domain.enums.Protocolo;
import com.prosup.proinsight.domain.enums.Sexo;
import com.prosup.proinsight.domain.enums.TesteFuncionalTipo;
import com.prosup.proinsight.domain.model.ClassificacaoLegivel;
import com.prosup.proinsight.domain.model.TabelaClassificacao;
import com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument;
import com.prosup.proinsight.infrastructure.persistence.document.ClienteDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoBioimpedanciaDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoFuncionalDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoImcDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoVo2MaxDocument;
import com.prosup.proinsight.infrastructure.persistence.document.ProtocoloAvaliacaoDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TabelaClassificacaoDocument;
import com.prosup.proinsight.infrastructure.persistence.mapper.TabelaClassificacaoMapper;
import com.prosup.proinsight.infrastructure.persistence.repository.TabelaClassificacaoRepository;
import com.prosup.proinsight.service.ReferenciaClassificacaoService;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Monta a camada visual do laudo: template por protocolo, classificação
 * humanizada, referência normativa do cliente e SVGs de régua/FC.
 */
@Component
public class LaudoVisualBuilder {

    private final TabelaClassificacaoRepository tabelaRepository;
    private final TabelaClassificacaoMapper tabelaMapper;
    private final ReferenciaClassificacaoService referenciaService;
    private final SvgChartRenderer charts;
    private final SilhouetteRenderer silhouettes;
    private final FuncionalAvatarProvider functionalAvatars;

    private record TabelaResolvida(TabelaClassificacao tabela, ReferenciaClassificacaoResponse referencia) {
    }

    public LaudoVisualBuilder(TabelaClassificacaoRepository tabelaRepository,
                              TabelaClassificacaoMapper tabelaMapper,
                              ReferenciaClassificacaoService referenciaService,
                              SvgChartRenderer charts,
                              SilhouetteRenderer silhouettes,
                              FuncionalAvatarProvider functionalAvatars) {
        this.tabelaRepository = tabelaRepository;
        this.tabelaMapper = tabelaMapper;
        this.referenciaService = referenciaService;
        this.charts = charts;
        this.silhouettes = silhouettes;
        this.functionalAvatars = functionalAvatars;
    }

    public LaudoPdfData.Visual construir(AvaliacaoFisicaDocument avaliacao,
                                         ClienteDocument cliente,
                                         ProtocoloAvaliacaoDocument protocolo,
                                         MedicaoDocument medicao) {
        if (medicao == null) {
            return null;
        }
        Protocolo tipo = tipo(protocolo, medicao);
        String template = template(tipo);
        Integer idade = idade(cliente, avaliacao);
        String sexo = sexo(cliente);

        LaudoPdfData.Referencia referencia = referencia(tipo, protocolo, cliente, medicao, idade);
        LaudoPdfData.Faixa faixaAtual = referencia == null ? null : referencia.faixas().stream()
            .filter(LaudoPdfData.Faixa::atual)
            .findFirst()
            .orElse(null);
        String classificacao = LaudoService.classificacaoPrincipal(medicao);
        String legivel;
        String cor;
        if (classificacao != null) {
            legivel = ClassificacaoLegivel.humanizar(classificacao);
            cor = ClassificacaoPalette.cor(classificacao);
        } else if (faixaAtual != null) {
            legivel = faixaAtual.rotulo();
            cor = faixaAtual.cor();
        } else {
            legivel = null;
            cor = ClassificacaoPalette.NEUTRO;
        }

        LaudoPdfData.Funcional funcional = funcional(medicao);
        if (funcional != null) {
            legivel = statusPercentil(funcional.percentilMedio());
            cor = corPercentil(funcional.percentilMedio());
        }

        String reguaSvg = referencia != null ? charts.regua(referencia) : null;
        String graficoFcSvg = medicao instanceof MedicaoVo2MaxDocument vo2
            ? charts.linhaFc(pontosFc(vo2))
            : null;

        return new LaudoPdfData.Visual(
            template,
            sexo,
            idade != null ? idade + " anos" : null,
            legivel,
            cor,
            referencia,
            reguaSvg,
            graficoFcSvg,
            composicao(medicao),
            funcional,
            silhueta(medicao, cliente)
        );
    }

    public String classificar(AvaliacaoFisicaDocument avaliacao,
                              ClienteDocument cliente,
                              ProtocoloAvaliacaoDocument protocolo,
                              MedicaoDocument medicao) {
        String armazenada = LaudoService.classificacaoPrincipal(medicao);
        if (armazenada != null) {
            return armazenada;
        }
        if (medicao == null) {
            return null;
        }
        Protocolo tipo = tipo(protocolo, medicao);
        Double marcador = marcador(tipo, medicao);
        if (marcador == null || !Double.isFinite(marcador)) {
            return null;
        }
        TabelaResolvida tabela = resolverTabela(protocolo, cliente, idade(cliente, avaliacao));
        if (tabela == null) {
            return null;
        }
        return referenciaService.classificar(tabela.referencia(), marcador);
    }

    private LaudoPdfData.Silhueta silhueta(MedicaoDocument medicao, ClienteDocument cliente) {
        if (!(medicao instanceof MedicaoBioimpedanciaDocument)) {
            return null;
        }
        Sexo sexo = cliente != null && cliente.getSexo() == Sexo.FEMININO
            ? Sexo.FEMININO
            : Sexo.MASCULINO;
        return new LaudoPdfData.Silhueta(
            silhouettes.frente(sexo),
            silhouettes.costas(sexo)
        );
    }

    private LaudoPdfData.Funcional funcional(MedicaoDocument medicao) {
        if (!(medicao instanceof MedicaoFuncionalDocument funcional)) {
            return null;
        }
        List<LaudoPdfData.Teste> testes = new ArrayList<>();
        for (TesteFuncionalTipo tipo : TesteFuncionalTipo.values()) {
            Double valor = valorTeste(funcional, tipo);
            Integer percentil = funcional.getPercentis() != null
                ? funcional.getPercentis().get(tipo.name())
                : null;
            if (valor == null && percentil == null) {
                continue;
            }
            Double percentilNumerico = percentil != null ? percentil.doubleValue() : null;
            testes.add(new LaudoPdfData.Teste(
                tipo.getNome(),
                numero(valor),
                tipo.getUnidade(),
                statusPercentil(percentilNumerico),
                corPercentil(percentilNumerico),
                percentil,
                functionalAvatars.dataUri(tipo),
                tipo.getNomeCurto()
            ));
        }
        if (testes.isEmpty()) {
            return null;
        }
        List<LaudoPdfData.Teste> listaTestes = List.copyOf(testes);
        return new LaudoPdfData.Funcional(
            LaudoService.mediaPercentis(funcional),
            listaTestes,
            charts.barrasPercentil(listaTestes)
        );
    }

    private static Double valorTeste(MedicaoFuncionalDocument funcional, TesteFuncionalTipo tipo) {
        return switch (tipo) {
            case SENTAR_LEVANTAR_30S -> funcional.getSentarLevantar30s();
            case FLEXAO_COTOVELO_30S -> funcional.getFlexaoCotovelo30s();
            case MARCHA_ESTACIONARIA_2MIN -> funcional.getMarchaEstacionaria2Min();
            case SENTAR_ALCANCAR_PES -> funcional.getSentarAlcancarPes();
            case ALCANCAR_COSTAS -> funcional.getAlcancarCostas();
            case LEVANTAR_CAMINHAR_2M5 -> funcional.getLevantarCaminhar25m();
        };
    }

    private static String statusPercentil(Double percentil) {
        if (percentil == null || percentil < 25) {
            return "Abaixo da média";
        }
        if (percentil <= 75) {
            return "Adequado para a idade";
        }
        return "Acima da média";
    }

    private static String corPercentil(Double percentil) {
        if (percentil == null || percentil < 25) {
            return ClassificacaoPalette.RISCO;
        }
        if (percentil <= 75) {
            return ClassificacaoPalette.NEUTRO;
        }
        return ClassificacaoPalette.EXCELENTE;
    }

    private static String numero(Double valor) {
        if (valor == null) {
            return null;
        }
        if (Math.abs(valor - Math.rint(valor)) < 1e-9) {
            return String.valueOf((long) Math.rint(valor));
        }
        return String.format(Locale.forLanguageTag("pt-BR"), "%.1f", valor);
    }

    private TabelaResolvida resolverTabela(ProtocoloAvaliacaoDocument protocolo,
                                            ClienteDocument cliente,
                                            Integer idade) {
        if (protocolo == null
            || protocolo.getTabelaClassificacaoId() == null
            || protocolo.getTabelaClassificacaoId().isBlank()) {
            return null;
        }
        TabelaClassificacaoDocument documento = tabelaRepository
            .findById(protocolo.getTabelaClassificacaoId())
            .orElse(null);
        if (documento == null) {
            return null;
        }
        TabelaClassificacao tabela = tabelaMapper.toDomain(documento);
        if (tabela == null || tabela.getRaiz() == null) {
            return null;
        }
        Sexo sexo = cliente != null ? cliente.getSexo() : null;
        ReferenciaClassificacaoResponse resolvida = referenciaService.extrair(tabela.getRaiz(), sexo, idade);
        if (resolvida == null || resolvida.niveis() == null || resolvida.niveis().isEmpty()) {
            return null;
        }
        return new TabelaResolvida(tabela, resolvida);
    }

    private LaudoPdfData.Referencia referencia(Protocolo tipo,
                                               ProtocoloAvaliacaoDocument protocolo,
                                               ClienteDocument cliente,
                                               MedicaoDocument medicao,
                                               Integer idade) {
        TabelaResolvida tabelaResolvida = resolverTabela(protocolo, cliente, idade);
        if (tabelaResolvida == null) {
            return null;
        }
        TabelaClassificacao tabela = tabelaResolvida.tabela();
        ReferenciaClassificacaoResponse resolvida = tabelaResolvida.referencia();
        Sexo sexo = cliente != null ? cliente.getSexo() : null;
        List<NivelReferenciaResponse> niveis = resolvida.niveis().stream()
            .filter(nivel -> nivel != null && (nivel.min() != null || nivel.max() != null))
            .toList();
        if (niveis.isEmpty()) {
            return null;
        }

        double min = niveis.stream()
            .map(NivelReferenciaResponse::min)
            .filter(Objects::nonNull)
            .mapToDouble(Double::doubleValue)
            .min()
            .orElse(0.0);
        boolean faixaInferiorAberta = niveis.stream().anyMatch(nivel -> nivel.min() == null);
        if (faixaInferiorAberta) {
            min = 0.0;
        }
        double maiorMin = niveis.stream()
            .map(NivelReferenciaResponse::min)
            .filter(Objects::nonNull)
            .mapToDouble(Double::doubleValue)
            .max()
            .orElse(min);
        double max = niveis.stream()
            .map(NivelReferenciaResponse::max)
            .filter(Objects::nonNull)
            .mapToDouble(Double::doubleValue)
            .max()
            .orElse(Double.NaN);
        if (!Double.isFinite(max) || max <= maiorMin) {
            max = Math.max(maiorMin * 1.2, maiorMin + 1.0);
        }

        Double marcador = marcador(tipo, medicao);
        if (marcador != null && Double.isFinite(marcador)) {
            if (marcador > max || Math.abs(marcador - max) < 1e-9) {
                max = marcador * 1.05;
            }
        }

        List<LaudoPdfData.Faixa> faixas = new ArrayList<>();
        for (int i = 0; i < niveis.size(); i++) {
            NivelReferenciaResponse nivel = niveis.get(i);
            double inicio = nivel.min() != null ? nivel.min() : min;
            double fim = nivel.max() != null ? nivel.max() : max;
            if (fim <= inicio) {
                continue;
            }
            String rotulo = nivel.classificacaoLegivel() != null
                ? nivel.classificacaoLegivel()
                : ClassificacaoLegivel.humanizar(nivel.classificacao());
            String cor = ClassificacaoPalette.cor(
                nivel.classificacao() != null ? nivel.classificacao() : rotulo);
            boolean atual = marcador != null
                && marcador >= inicio
                && (marcador < fim || i == niveis.size() - 1);
            faixas.add(new LaudoPdfData.Faixa(rotulo, inicio, fim, cor, atual, nivel.classificacao()));
        }
        if (faixas.isEmpty()) {
            return null;
        }
        List<LaudoPdfData.Faixa> faixasImutaveis = List.copyOf(faixas);
        LaudoPdfData.Tabela tabelaReferencia = LaudoReferenciaTableBuilder.construir(
            tabela.getRaiz(),
            sexo,
            idade,
            resolvida,
            faixasImutaveis
        );
        return new LaudoPdfData.Referencia(
            titulo(tipo),
            unidade(tipo, protocolo),
            contexto(tipo, resolvida, cliente, idade),
            marcador,
            min,
            max,
            faixasImutaveis,
            tabelaReferencia
        );
    }

    private LaudoPdfData.Composicao composicao(MedicaoDocument medicao) {
        if (!(medicao instanceof MedicaoBioimpedanciaDocument bio)) {
            return null;
        }
        Double peso = bio.getPesoKg();
        Double percentualGordura = bio.getPercentualGordura();
        Double percentualMagra = percentual(peso, bio.getMassaMagraKg());
        Double percentualGorda = percentual(peso, bio.getMassaGordaKg());
        if (percentualMagra == null && percentualGordura != null) {
            percentualMagra = Math.max(0.0, 100.0 - percentualGordura);
        }
        if (percentualGorda == null) {
            percentualGorda = percentualGordura;
        }
        Double imc = null;
        if (peso != null && bio.getAlturaCm() != null && bio.getAlturaCm() > 0) {
            double metros = bio.getAlturaCm() / 100.0;
            imc = peso / (metros * metros);
        }
        return new LaudoPdfData.Composicao(
            peso,
            bio.getAlturaCm(),
            imc,
            percentualGordura,
            percentualMagra,
            percentualGorda,
            bio.getMassaMagraKg(),
            bio.getMassaGordaKg(),
            bio.getAguaCorporalPercentual(),
            bio.getGorduraVisceral(),
            bio.getTmbKcal(),
            bio.getIdadeMetabolica(),
            charts.donutComposicao(percentualMagra, percentualGorda)
        );
    }

    private static Double percentual(Double peso, Double massa) {
        if (peso == null || peso <= 0 || massa == null) {
            return null;
        }
        return massa / peso * 100.0;
    }

    private static String template(Protocolo tipo) {
        if (tipo == null) {
            return "laudo";
        }
        return switch (tipo) {
            case COOPER -> "laudo-cooper";
            case ESTEIRA_INCREMENTAL -> "laudo-esteira";
            case IMC -> "laudo-imc";
            case BIOIMPEDANCIA -> "laudo-bioimpedancia";
            case AVALIACAO_FUNCIONAL_IDOSO -> "laudo-fullerton";
            default -> "laudo";
        };
    }

    private static Protocolo tipo(ProtocoloAvaliacaoDocument protocolo, MedicaoDocument medicao) {
        if (medicao instanceof MedicaoVo2MaxDocument vo2 && vo2.getProtocolo() != null) {
            return vo2.getProtocolo();
        }
        if (protocolo != null && protocolo.getProtocolo() != null) {
            return protocolo.getProtocolo();
        }
        if (medicao instanceof MedicaoImcDocument) {
            return Protocolo.IMC;
        }
        if (medicao instanceof MedicaoBioimpedanciaDocument) {
            return Protocolo.BIOIMPEDANCIA;
        }
        if (medicao instanceof MedicaoFuncionalDocument) {
            return Protocolo.AVALIACAO_FUNCIONAL_IDOSO;
        }
        return null;
    }

    private static Double marcador(Protocolo tipo, MedicaoDocument medicao) {
        if (tipo == Protocolo.COOPER && medicao instanceof MedicaoVo2MaxDocument vo2
            && vo2.getDistanciaMetros() != null) {
            return vo2.getDistanciaMetros().doubleValue();
        }
        return LaudoService.valorPrincipal(medicao);
    }

    private static String titulo(Protocolo tipo) {
        if (tipo == null) {
            return "Régua normativa";
        }
        return switch (tipo) {
            case COOPER -> "Régua normativa — distância percorrida (Cooper 12 min)";
            case ESTEIRA_INCREMENTAL -> "Régua normativa — VO₂ máx. (ACSM/AHA)";
            case IMC -> "Régua normativa — IMC (OMS)";
            case BIOIMPEDANCIA -> "Régua normativa — percentual de gordura";
            case AVALIACAO_FUNCIONAL_IDOSO -> "Régua normativa — percentil";
        };
    }

    private static String unidade(Protocolo tipo, ProtocoloAvaliacaoDocument protocolo) {
        if (tipo == Protocolo.COOPER) {
            return "m";
        }
        if (tipo != null) {
            return switch (tipo) {
                case ESTEIRA_INCREMENTAL -> "mL/kg/min";
                case IMC -> "kg/m²";
                case BIOIMPEDANCIA -> "%";
                case AVALIACAO_FUNCIONAL_IDOSO -> "percentil";
                case COOPER -> "m";
            };
        }
        return protocolo != null && protocolo.getUnidadeMedida() != null
            ? protocolo.getUnidadeMedida()
            : "";
    }

    private static String contexto(Protocolo tipo,
                                   ReferenciaClassificacaoResponse referencia,
                                   ClienteDocument cliente,
                                   Integer idade) {
        if (tipo == Protocolo.IMC) {
            return "Classificação OMS para adultos";
        }
        List<String> partes = new ArrayList<>();
        Sexo sexo = referencia.sexo() != null
            ? sexoDoCodigo(referencia.sexo())
            : (cliente != null ? cliente.getSexo() : null);
        if (sexo != null) {
            partes.add(rotuloSexo(sexo));
        }
        if (idade != null) {
            partes.add(idade + " anos");
        }
        Integer idadeMin = referencia.idadeMin();
        Integer idadeMax = referencia.idadeMax();
        if (idadeMin != null && idadeMax != null) {
            partes.add("faixa " + idadeMin + " a " + idadeMax + " anos");
        } else if (idadeMin != null) {
            partes.add("a partir de " + idadeMin + " anos");
        } else if (idadeMax != null) {
            partes.add("até " + idadeMax + " anos");
        }
        String contexto = String.join(" · ", partes);
        if (tipo == Protocolo.BIOIMPEDANCIA) {
            return contexto.isBlank() ? "Classificação ACSM" : "ACSM · " + contexto;
        }
        if (tipo == Protocolo.ESTEIRA_INCREMENTAL) {
            return contexto.isBlank() ? "Classificação ACSM/AHA" : "ACSM/AHA · " + contexto;
        }
        return contexto;
    }

    private static Sexo sexoDoCodigo(String codigo) {
        try {
            return Sexo.valueOf(codigo);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String sexo(ClienteDocument cliente) {
        return cliente != null && cliente.getSexo() != null ? rotuloSexo(cliente.getSexo()) : null;
    }

    private static String rotuloSexo(Sexo sexo) {
        return sexo == Sexo.MASCULINO ? "Masculino" : "Feminino";
    }

    private static Integer idade(ClienteDocument cliente, AvaliacaoFisicaDocument avaliacao) {
        LocalDate nascimento = cliente != null ? cliente.getDataNascimento() : null;
        if (nascimento == null) {
            return null;
        }
        LocalDate referencia = avaliacao != null && avaliacao.getCreatedAt() != null
            ? LocalDate.ofInstant(avaliacao.getCreatedAt(), ZoneId.systemDefault())
            : LocalDate.now();
        int anos = Period.between(nascimento, referencia).getYears();
        return Math.max(anos, 0);
    }

    private static List<SvgChartRenderer.Ponto> pontosFc(MedicaoVo2MaxDocument vo2) {
        Map<Integer, Integer> porTempo = new TreeMap<>();
        if (vo2.getFrequenciasCardiacas() != null) {
            for (MedicaoVo2MaxDocument.MedicaoFrequenciaCardiacaDocument fc : vo2.getFrequenciasCardiacas()) {
                if (fc != null && fc.getFcBpm() > 0) {
                    porTempo.put(fc.getTempoDecorridoSegundos(), fc.getFcBpm());
                }
            }
        }
        if (vo2.getFrequenciaCardiacaBpm() != null && vo2.getFrequenciaCardiacaBpm() > 0) {
            int tempo = vo2.getTempoSegundos() != null ? vo2.getTempoSegundos() : 600;
            porTempo.putIfAbsent(tempo, vo2.getFrequenciaCardiacaBpm());
        }
        return porTempo.entrySet().stream()
            .map(entrada -> new SvgChartRenderer.Ponto(entrada.getKey(), entrada.getValue()))
            .toList();
    }
}

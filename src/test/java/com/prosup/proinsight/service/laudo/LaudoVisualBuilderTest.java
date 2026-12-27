package com.prosup.proinsight.service.laudo;

import com.prosup.proinsight.api.dto.response.LaudoPdfData;
import com.prosup.proinsight.api.dto.response.NivelReferenciaResponse;
import com.prosup.proinsight.api.dto.response.ReferenciaClassificacaoResponse;
import com.prosup.proinsight.domain.enums.Protocolo;
import com.prosup.proinsight.domain.enums.Sexo;
import com.prosup.proinsight.domain.enums.TipoLimite;
import com.prosup.proinsight.domain.model.TabelaClassificacao;
import com.prosup.proinsight.domain.model.composite.Component;
import com.prosup.proinsight.domain.model.composite.classes.NivelVo2Max;
import com.prosup.proinsight.domain.model.composite.tabelas.TabelaClassificacaoGenerica;
import com.prosup.proinsight.domain.model.composite.tabelas.TabelaIdade;
import com.prosup.proinsight.domain.model.composite.tabelas.TabelaSexo;
import com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument;
import com.prosup.proinsight.infrastructure.persistence.document.ClienteDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoBioimpedanciaDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoFuncionalDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoImcDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoVo2MaxDocument;
import com.prosup.proinsight.infrastructure.persistence.document.ProtocoloAvaliacaoDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TabelaClassificacaoDocument;
import com.prosup.proinsight.infrastructure.persistence.mapper.TabelaClassificacaoMapper;
import com.prosup.proinsight.infrastructure.persistence.repository.TabelaClassificacaoRepository;
import com.prosup.proinsight.service.ReferenciaClassificacaoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LaudoVisualBuilderTest {

    @Mock
    private TabelaClassificacaoRepository tabelaRepository;
    @Mock
    private TabelaClassificacaoMapper tabelaMapper;
    @Mock
    private ReferenciaClassificacaoService referenciaService;

    private LaudoVisualBuilder builder;

    @BeforeEach
    void setUp() {
        builder = new LaudoVisualBuilder(
            tabelaRepository,
            tabelaMapper,
            referenciaService,
            new SvgChartRenderer(),
            new SilhouetteRenderer(),
            new FuncionalAvatarProvider()
        );
    }

    @Test
    @DisplayName("monta visual Cooper com regua por distancia, faixa atual e grafico de FC")
    void montaVisualCooper() {
        TabelaClassificacaoDocument documento = new TabelaClassificacaoDocument();
        documento.setId("classificacao_cooper_12min");
        TabelaClassificacao tabela = new TabelaClassificacao(
            "classificacao_cooper_12min", "Cooper", mock(Component.class));

        when(tabelaRepository.findById("classificacao_cooper_12min")).thenReturn(Optional.of(documento));
        when(tabelaMapper.toDomain(documento)).thenReturn(tabela);
        when(referenciaService.extrair(eq(tabela.getRaiz()), eq(Sexo.MASCULINO), any()))
            .thenReturn(new ReferenciaClassificacaoResponse(
                "MASCULINO", 30, 39, List.of(
                    new NivelReferenciaResponse("MUITO_RUIM", "Muito ruim", null, 1600.0, "<", "<="),
                    new NivelReferenciaResponse("RUIM", "Ruim", 1600.0, 2200.0, ">=", "<"),
                    new NivelReferenciaResponse("MEDIO", "Médio", 2200.0, 2400.0, ">=", "<"),
                    new NivelReferenciaResponse("BOM", "Bom", 2400.0, 2800.0, ">=", "<"),
                    new NivelReferenciaResponse("EXCELENTE", "Excelente", 2800.0, null, ">=", "<=")
                )
            ));

        LaudoPdfData.Visual visual = builder.construir(
            avaliacao(), cliente(), protocolo(), medicao());

        assertThat(visual.template()).isEqualTo("laudo-cooper");
        assertThat(visual.clienteIdade()).isEqualTo("36 anos");
        assertThat(visual.classificacaoLegivel()).isEqualTo("Bom");
        assertThat(visual.classificacaoCor()).isEqualTo(ClassificacaoPalette.BOM);
        assertThat(visual.reguaSvg()).contains("<svg");
        assertThat(visual.graficoFcSvg()).contains("<svg");
        assertThat(visual.referencia().marcador()).isEqualTo(2400.0);
        assertThat(visual.referencia().contexto()).contains("Masculino", "36 anos", "30 a 39");
        assertThat(visual.referencia().faixas())
            .filteredOn(LaudoPdfData.Faixa::atual)
            .singleElement()
            .satisfies(faixa -> {
                assertThat(faixa.rotulo()).isEqualTo("Bom");
                assertThat(faixa.codigo()).isEqualTo("BOM");
            });

        LaudoPdfData.Tabela tabelaVisual = visual.referencia().tabela();
        assertThat(tabelaVisual).isNotNull();
        assertThat(tabelaVisual.flat()).isFalse();
        assertThat(tabelaVisual.colunas()).containsExactly(
            "Idade", "Muito ruim", "Ruim", "Médio", "Bom", "Excelente");
        assertThat(tabelaVisual.linhas()).singleElement().satisfies(linha -> {
            assertThat(linha.atual()).isTrue();
            assertThat(linha.celulas()).extracting(LaudoPdfData.Celula::valor)
                .containsExactly("30–39 anos", "≤ 1.600", "1.600–2.200", "2.200–2.400",
                    "2.400–2.800", "≥ 2.800");
            assertThat(linha.celulas().get(4).atual()).isTrue();
            assertThat(linha.celulas().get(4).cor()).isEqualTo(ClassificacaoPalette.BOM);
            assertThat(linha.celulas().get(4).corTexto()).isEqualTo("#ffffff");
        });

        assertThat(visual.graficoFcSvg()).contains("viewBox=\"0 0 1000 310\"");
    }

    @Test
    @DisplayName("monta tabela completa por sexo e faixa etaria a partir da arvore de classificacao")
    void montaTabelaCompletaPorSexoEFaixaEtaria() {
        TabelaClassificacaoGenerica raiz = new TabelaClassificacaoGenerica();

        TabelaSexo feminino = new TabelaSexo(Sexo.FEMININO);
        TabelaIdade femininoJovem = new TabelaIdade(18, 29);
        femininoJovem.add(new NivelVo2Max("FEMININO_JOVEM", 0.0, 10.0));
        feminino.add(femininoJovem);
        raiz.add(feminino);

        TabelaSexo masculino = new TabelaSexo(Sexo.MASCULINO);
        TabelaIdade masculinoJovem = new TabelaIdade(18, 29);
        masculinoJovem.add(new NivelVo2Max("MUITO_RUIM", null, 30.0,
            TipoLimite.INCLUSIVO, TipoLimite.EXCLUSIVO));
        masculinoJovem.add(new NivelVo2Max("MEDIO", 30.0, 35.0,
            TipoLimite.INCLUSIVO, TipoLimite.EXCLUSIVO));
        masculinoJovem.add(new NivelVo2Max("BOM", 35.0, null,
            TipoLimite.INCLUSIVO, TipoLimite.INCLUSIVO));
        masculino.add(masculinoJovem);

        TabelaIdade masculinoAdulto = new TabelaIdade(30, 39);
        masculinoAdulto.add(new NivelVo2Max("BOM", 36.0, null,
            TipoLimite.INCLUSIVO, TipoLimite.INCLUSIVO));
        masculinoAdulto.add(new NivelVo2Max("MEDIO", 32.0, 36.0,
            TipoLimite.INCLUSIVO, TipoLimite.EXCLUSIVO));
        masculinoAdulto.add(new NivelVo2Max("MUITO_RUIM", null, 32.0,
            TipoLimite.INCLUSIVO, TipoLimite.EXCLUSIVO));
        masculino.add(masculinoAdulto);
        raiz.add(masculino);

        TabelaClassificacao tabela = new TabelaClassificacao("tabela_composta", "Composta", raiz);
        TabelaClassificacaoDocument documento = new TabelaClassificacaoDocument();
        documento.setId("tabela_composta");
        when(tabelaRepository.findById("classificacao_cooper_12min")).thenReturn(Optional.of(documento));
        when(tabelaMapper.toDomain(documento)).thenReturn(tabela);
        when(referenciaService.extrair(eq(raiz), eq(Sexo.MASCULINO), any()))
            .thenReturn(new ReferenciaClassificacaoResponse(
                "MASCULINO", 30, 39, List.of(
                    new NivelReferenciaResponse("MUITO_RUIM", "Muito ruim", null, 32.0, null, "EXCLUSIVO"),
                    new NivelReferenciaResponse("MEDIO", "Médio", 32.0, 36.0, "INCLUSIVO", "EXCLUSIVO"),
                    new NivelReferenciaResponse("BOM", "Bom", 36.0, null, "INCLUSIVO", null)
                )
            ));

        MedicaoVo2MaxDocument medicao = medicao();
        medicao.setDistanciaMetros(40);

        LaudoPdfData.Visual visual = builder.construir(
            avaliacao(), cliente(), protocolo(), medicao);

        LaudoPdfData.Tabela resultado = visual.referencia().tabela();
        assertThat(resultado).isNotNull();
        assertThat(resultado.flat()).isFalse();
        assertThat(resultado.colunas()).containsExactly(
            "Idade", "Muito ruim", "Médio", "Bom");
        assertThat(resultado.linhas()).hasSize(2);
        assertThat(resultado.linhas().get(0).atual()).isFalse();
        assertThat(resultado.linhas().get(0).celulas())
            .extracting(LaudoPdfData.Celula::valor)
            .containsExactly("18–29 anos", "< 30", "30–35", "≥ 35");
        assertThat(resultado.linhas().get(1).atual()).isTrue();
        assertThat(resultado.linhas().get(1).celulas())
            .extracting(LaudoPdfData.Celula::valor)
            .containsExactly("30–39 anos", "< 32", "32–36", "≥ 36");
        assertThat(resultado.linhas().get(1).celulas())
            .filteredOn(LaudoPdfData.Celula::atual)
            .singleElement()
            .satisfies(celula -> {
                assertThat(celula.valor()).isEqualTo("≥ 36");
                assertThat(celula.cor()).isEqualTo(ClassificacaoPalette.BOM);
                assertThat(celula.corTexto()).isEqualTo("#ffffff");
            });
    }

    @Test
    @DisplayName("monta visual de esteira incremental com template dedicado, regua VO2 e curva de FC")
    void montaVisualEsteiraIncremental() {
        TabelaClassificacaoDocument documento = new TabelaClassificacaoDocument();
        documento.setId("classificacao_esteira_incremental");
        TabelaClassificacao tabela = new TabelaClassificacao(
            "classificacao_esteira_incremental", "Esteira incremental", mock(Component.class));

        when(tabelaRepository.findById("classificacao_esteira_incremental")).thenReturn(Optional.of(documento));
        when(tabelaMapper.toDomain(documento)).thenReturn(tabela);
        when(referenciaService.extrair(eq(tabela.getRaiz()), eq(Sexo.MASCULINO), any()))
            .thenReturn(new ReferenciaClassificacaoResponse(
                "MASCULINO", 30, 39, List.of(
                    new NivelReferenciaResponse("MUITO_RUIM", "Muito ruim", null, 31.0, "<", "<="),
                    new NivelReferenciaResponse("RUIM", "Ruim", 31.0, 35.0, ">=", "<"),
                    new NivelReferenciaResponse("MÉDIO", "Médio", 35.0, 40.0, ">=", "<"),
                    new NivelReferenciaResponse("BOM", "Bom", 40.0, 44.0, ">=", "<"),
                    new NivelReferenciaResponse("EXCELENTE", "Excelente", 44.0, null, ">=", null)
                )
            ));

        ProtocoloAvaliacaoDocument protocolo = new ProtocoloAvaliacaoDocument();
        protocolo.setId("protocolo_vo2max_esteira_incremental");
        protocolo.setNome("Esteira Incremental");
        protocolo.setProtocolo(Protocolo.ESTEIRA_INCREMENTAL);
        protocolo.setTabelaClassificacaoId("classificacao_esteira_incremental");

        MedicaoVo2MaxDocument medicao = new MedicaoVo2MaxDocument();
        medicao.setProtocolo(Protocolo.ESTEIRA_INCREMENTAL);
        medicao.setTempoSegundos(720);
        medicao.setVelocidadeKmh(10.5);
        medicao.setInclinacaoPercent(4.0);
        medicao.setFrequenciaCardiacaBpm(176);
        medicao.setVo2MaxCalculado(42.5);
        medicao.setMetsCalculado(12.1);
        medicao.setClassificacaoVo2("BOM");
        medicao.setFrequenciasCardiacas(List.of(
            new MedicaoVo2MaxDocument.MedicaoFrequenciaCardiacaDocument(0, 90),
            new MedicaoVo2MaxDocument.MedicaoFrequenciaCardiacaDocument(240, 132),
            new MedicaoVo2MaxDocument.MedicaoFrequenciaCardiacaDocument(480, 158),
            new MedicaoVo2MaxDocument.MedicaoFrequenciaCardiacaDocument(720, 176)
        ));

        LaudoPdfData.Visual visual = builder.construir(
            avaliacao(), cliente(), protocolo, medicao);

        assertThat(visual.template()).isEqualTo("laudo-esteira");
        assertThat(visual.classificacaoLegivel()).isEqualTo("Bom");
        assertThat(visual.classificacaoCor()).isEqualTo(ClassificacaoPalette.BOM);
        assertThat(visual.reguaSvg()).contains("<svg");
        assertThat(visual.graficoFcSvg()).contains("<svg");
        assertThat(visual.composicao()).isNull();
        assertThat(visual.silhueta()).isNull();
        assertThat(visual.referencia().unidade()).isEqualTo("mL/kg/min");
        assertThat(visual.referencia().marcador()).isEqualTo(42.5);
        assertThat(visual.referencia().contexto()).contains("ACSM/AHA", "Masculino", "30 a 39");
        assertThat(visual.referencia().faixas())
            .filteredOn(LaudoPdfData.Faixa::atual)
            .singleElement()
            .extracting(LaudoPdfData.Faixa::rotulo)
            .isEqualTo("Bom");
    }

    @Test
    @DisplayName("monta visual IMC com template dedicado, regua OMS e primeira faixa aberta")
    void montaVisualImc() {
        TabelaClassificacaoDocument documento = new TabelaClassificacaoDocument();
        documento.setId("classificacao_imc_oms");
        TabelaClassificacao tabela = new TabelaClassificacao(
            "classificacao_imc_oms", "IMC", mock(Component.class));

        when(tabelaRepository.findById("classificacao_imc_oms")).thenReturn(Optional.of(documento));
        when(tabelaMapper.toDomain(documento)).thenReturn(tabela);
        when(referenciaService.extrair(eq(tabela.getRaiz()), any(), any()))
            .thenReturn(new ReferenciaClassificacaoResponse(
                null, null, null, List.of(
                    new NivelReferenciaResponse("ABAIXO_DO_PESO", "Abaixo do peso", null, 18.5, null, "<"),
                    new NivelReferenciaResponse("NORMAL", "Normal", 18.5, 25.0, ">=", "<"),
                    new NivelReferenciaResponse("SOBREPESO", "Sobrepeso", 25.0, 30.0, ">=", "<"),
                    new NivelReferenciaResponse("OBESIDADE_I", "Obesidade I", 30.0, 35.0, ">=", "<"),
                    new NivelReferenciaResponse("OBESIDADE_II", "Obesidade II", 35.0, 40.0, ">=", "<"),
                    new NivelReferenciaResponse("OBESIDADE_III", "Obesidade III", 40.0, null, ">=", null)
                )
            ));

        ProtocoloAvaliacaoDocument protocolo = new ProtocoloAvaliacaoDocument();
        protocolo.setId("protocolo_imc_oms");
        protocolo.setNome("IMC - OMS");
        protocolo.setProtocolo(Protocolo.IMC);
        protocolo.setTabelaClassificacaoId("classificacao_imc_oms");

        MedicaoImcDocument medicao = new MedicaoImcDocument();
        medicao.setMassaCorporalGramas(82_400);
        medicao.setAlturaCm(178);
        medicao.setImcCalculado(26.0);
        medicao.setClassificacaoImc("SOBREPESO");

        LaudoPdfData.Visual visual = builder.construir(
            avaliacao(), cliente(), protocolo, medicao);

        assertThat(visual.template()).isEqualTo("laudo-imc");
        assertThat(visual.classificacaoLegivel()).isEqualTo("Sobrepeso");
        assertThat(visual.classificacaoCor()).isEqualTo(ClassificacaoPalette.ATENCAO);
        assertThat(visual.graficoFcSvg()).isNull();
        assertThat(visual.reguaSvg()).contains("<svg");
        assertThat(visual.referencia().unidade()).isEqualTo("kg/m²");
        assertThat(visual.referencia().marcador()).isEqualTo(26.0);
        assertThat(visual.referencia().contexto()).isEqualTo("Classificação OMS para adultos");
        assertThat(visual.referencia().faixas()).hasSize(6);
        assertThat(visual.referencia().faixas().get(0).min()).isZero();
        assertThat(visual.referencia().faixas().get(0).max()).isEqualTo(18.5);
        assertThat(visual.referencia().faixas())
            .filteredOn(LaudoPdfData.Faixa::atual)
            .singleElement()
            .extracting(LaudoPdfData.Faixa::rotulo)
            .isEqualTo("Sobrepeso");

        LaudoPdfData.Tabela tabelaVisual = visual.referencia().tabela();
        assertThat(tabelaVisual).isNotNull();
        assertThat(tabelaVisual.flat()).isTrue();
        assertThat(tabelaVisual.colunas()).containsExactly("Classificação", "Faixa (kg/m²)");
        assertThat(tabelaVisual.linhas()).hasSize(6);
        assertThat(tabelaVisual.linhas().get(0).celulas())
            .extracting(LaudoPdfData.Celula::valor)
            .containsExactly("Abaixo do peso", "< 18,5");
        assertThat(tabelaVisual.linhas().get(5).celulas())
            .extracting(LaudoPdfData.Celula::valor)
            .containsExactly("Obesidade III", "≥ 40");
        assertThat(tabelaVisual.linhas().get(2).atual()).isTrue();
        assertThat(tabelaVisual.linhas().get(2).celulas().get(0).atual()).isTrue();
        assertThat(tabelaVisual.linhas().get(2).celulas().get(0).cor())
            .isEqualTo(ClassificacaoPalette.ATENCAO);
        assertThat(tabelaVisual.linhas().get(2).celulas().get(0).corTexto()).isEqualTo("#0f172a");
    }

    @Test
    @DisplayName("monta visual de bioimpedancia com template dedicado, composicao e faixa ACSM")
    void montaVisualBioimpedancia() {
        TabelaClassificacaoDocument documento = new TabelaClassificacaoDocument();
        documento.setId("classificacao_gordura_corporal");
        TabelaClassificacao tabela = new TabelaClassificacao(
            "classificacao_gordura_corporal", "Gordura corporal", mock(Component.class));

        when(tabelaRepository.findById("classificacao_gordura_corporal")).thenReturn(Optional.of(documento));
        when(tabelaMapper.toDomain(documento)).thenReturn(tabela);
        when(referenciaService.extrair(eq(tabela.getRaiz()), eq(Sexo.MASCULINO), any()))
            .thenReturn(new ReferenciaClassificacaoResponse(
                "MASCULINO", 30, 39, List.of(
                    new NivelReferenciaResponse("ATLETA", "Atleta", 2.0, 11.3, ">=", "<"),
                    new NivelReferenciaResponse("EXCELENTE", "Excelente", 11.3, 13.8, ">=", "<"),
                    new NivelReferenciaResponse("BOM", "Bom", 13.8, 17.4, ">=", "<"),
                    new NivelReferenciaResponse("MEDIO", "Médio", 17.4, 20.4, ">=", "<"),
                    new NivelReferenciaResponse("ABAIXO_DA_MEDIA", "Abaixo da média", 20.4, 24.1, ">=", "<"),
                    new NivelReferenciaResponse("RISCO", "Risco", 24.1, null, ">=", null)
                )
            ));

        ProtocoloAvaliacaoDocument protocolo = new ProtocoloAvaliacaoDocument();
        protocolo.setId("protocolo_bioimpedancia");
        protocolo.setNome("Bioimpedancia");
        protocolo.setProtocolo(Protocolo.BIOIMPEDANCIA);
        protocolo.setTabelaClassificacaoId("classificacao_gordura_corporal");

        MedicaoBioimpedanciaDocument medicao = new MedicaoBioimpedanciaDocument();
        medicao.setPesoKg(72.4);
        medicao.setAlturaCm(170);
        medicao.setPercentualGordura(16.0);
        medicao.setMassaMagraKg(51.8);
        medicao.setMassaGordaKg(20.6);
        medicao.setAguaCorporalPercentual(55.0);
        medicao.setGorduraVisceral(8.0);
        medicao.setTmbKcal(1600.0);
        medicao.setIdadeMetabolica(32);

        LaudoPdfData.Visual visual = builder.construir(
            avaliacao(), cliente(), protocolo, medicao);

        assertThat(visual.template()).isEqualTo("laudo-bioimpedancia");
        assertThat(visual.classificacaoLegivel()).isEqualTo("Bom");
        assertThat(visual.classificacaoCor()).isEqualTo(ClassificacaoPalette.BOM);
        assertThat(visual.reguaSvg()).contains("<svg");
        assertThat(visual.graficoFcSvg()).isNull();
        assertThat(visual.referencia().unidade()).isEqualTo("%");
        assertThat(visual.referencia().contexto()).contains("ACSM", "Masculino", "30 a 39");
        assertThat(visual.composicao()).isNotNull();
        assertThat(visual.composicao().percentualMagra()).isCloseTo(71.5, within(0.1));
        assertThat(visual.composicao().percentualGorda()).isCloseTo(28.4, within(0.1));
        assertThat(visual.composicao().imc()).isCloseTo(25.05, within(0.01));
        assertThat(visual.composicao().graficoComposicaoSvg())
            .contains("<svg", "Composição corporal", "71,5%", "MASSA MAGRA");
        assertThat(visual.referencia().tabela()).isNotNull();
        assertThat(visual.referencia().tabela().flat()).isFalse();
        assertThat(visual.referencia().tabela().colunas()).containsExactly(
            "Idade", "Atleta", "Excelente", "Bom", "Médio", "Abaixo da média", "Risco");
        assertThat(visual.referencia().tabela().linhas()).singleElement().satisfies(linha -> {
            assertThat(linha.atual()).isTrue();
            assertThat(linha.celulas()).extracting(LaudoPdfData.Celula::valor)
                .containsExactly("30–39 anos", "2–11,3", "11,3–13,8", "13,8–17,4",
                    "17,4–20,4", "20,4–24,1", "≥ 24,1");
            assertThat(linha.celulas().get(3).atual()).isTrue();
        });
        assertThat(visual.silhueta()).isNotNull();
        assertThat(visual.silhueta().frenteSvg()).contains("<svg", "Silhueta frontal");
        assertThat(visual.silhueta().costasSvg()).contains("<svg", "Silhueta dorsal");
    }

    @Test
    @DisplayName("monta visual Fullerton com template dedicado, testes e status por percentil")
    void montaVisualFullerton() {
        ProtocoloAvaliacaoDocument protocolo = new ProtocoloAvaliacaoDocument();
        protocolo.setId("protocolo_avaliacao_funcional_idoso");
        protocolo.setNome("Avaliação Funcional do Idoso (Fullerton)");
        protocolo.setProtocolo(Protocolo.AVALIACAO_FUNCIONAL_IDOSO);
        protocolo.setTabelaClassificacaoId(null);

        MedicaoFuncionalDocument medicao = new MedicaoFuncionalDocument();
        medicao.setSentarLevantar30s(18.0);
        medicao.setFlexaoCotovelo30s(14.0);
        medicao.setMarchaEstacionaria2Min(96.0);
        medicao.setSentarAlcancarPes(-2.0);
        medicao.setAlcancarCostas(3.0);
        medicao.setLevantarCaminhar25m(6.4);
        Map<String, Integer> percentis = new LinkedHashMap<>();
        percentis.put("SENTAR_LEVANTAR_30S", 80);
        percentis.put("FLEXAO_COTOVELO_30S", 62);
        percentis.put("MARCHA_ESTACIONARIA_2MIN", 45);
        percentis.put("SENTAR_ALCANCAR_PES", 20);
        percentis.put("ALCANCAR_COSTAS", null);
        percentis.put("LEVANTAR_CAMINHAR_2M5", 75);
        medicao.setPercentis(percentis);

        LaudoPdfData.Visual visual = builder.construir(
            avaliacao(), cliente(), protocolo, medicao);

        assertThat(visual.template()).isEqualTo("laudo-fullerton");
        assertThat(visual.classificacaoLegivel()).isEqualTo("Adequado para a idade");
        assertThat(visual.classificacaoCor()).isEqualTo(ClassificacaoPalette.NEUTRO);
        assertThat(visual.referencia()).isNull();
        assertThat(visual.reguaSvg()).isNull();
        assertThat(visual.graficoFcSvg()).isNull();
        assertThat(visual.composicao()).isNull();
        assertThat(visual.silhueta()).isNull();

        assertThat(visual.funcional()).isNotNull();
        assertThat(visual.funcional().percentilMedio()).isCloseTo(56.4, within(0.01));
        assertThat(visual.funcional().testes()).hasSize(6);

        assertThat(visual.funcional().testes().get(0).nome())
            .isEqualTo("Sentar e levantar da cadeira em 30 segundos");
        assertThat(visual.funcional().testes().get(0).valor()).isEqualTo("18");
        assertThat(visual.funcional().testes().get(0).unidade()).isEqualTo("repetições");
        assertThat(visual.funcional().testes().get(0).status()).isEqualTo("Acima da média");
        assertThat(visual.funcional().testes().get(0).cor()).isEqualTo(ClassificacaoPalette.EXCELENTE);
        assertThat(visual.funcional().testes().get(0).percentil()).isEqualTo(80);
        assertThat(visual.funcional().testes().get(0).apelido()).isEqualTo("Sentar e levantar 30s");
        assertThat(visual.funcional().graficoPercentisSvg())
            .contains("<svg", "Percentis por teste funcional", "P80", "Abaixo do P5");
        assertThat(visual.funcional().testes())
            .allSatisfy(teste -> assertThat(teste.avatarDataUri())
                .startsWith("data:image/png;base64,"));

        assertThat(visual.funcional().testes().get(5).valor()).isEqualTo("6,4");
        assertThat(visual.funcional().testes().get(5).status()).isEqualTo("Adequado para a idade");

        assertThat(visual.funcional().testes())
            .filteredOn(teste -> teste.nome().equals("Alcançar as costas"))
            .singleElement()
            .satisfies(teste -> {
                assertThat(teste.status()).isEqualTo("Abaixo da média");
                assertThat(teste.cor()).isEqualTo(ClassificacaoPalette.RISCO);
                assertThat(teste.percentil()).isNull();
            });
    }

    @Test
    @DisplayName("mantem template Cooper sem regua quando protocolo nao tem tabela")
    void semTabelaMantemTemplateSemRegua() {
        ProtocoloAvaliacaoDocument protocolo = protocolo();
        protocolo.setTabelaClassificacaoId(null);

        LaudoPdfData.Visual visual = builder.construir(
            avaliacao(), cliente(), protocolo, medicao());

        assertThat(visual.template()).isEqualTo("laudo-cooper");
        assertThat(visual.referencia()).isNull();
        assertThat(visual.reguaSvg()).isNull();
        assertThat(visual.graficoFcSvg()).contains("<svg");
    }

    @Test
    @DisplayName("classifica pela tabela quando a classificacao nao foi persistida")
    void classificaPelaTabelaQuandoAusente() {
        TabelaClassificacaoDocument documento = new TabelaClassificacaoDocument();
        documento.setId("classificacao_cooper_12min");
        TabelaClassificacao tabela = new TabelaClassificacao(
            "classificacao_cooper_12min", "Cooper", mock(Component.class));
        ReferenciaClassificacaoResponse referencia = new ReferenciaClassificacaoResponse(
            "MASCULINO", 30, 39, List.of(
                new NivelReferenciaResponse("MUITO_RUIM", "Muito ruim", null, 1600.0, "<", "<="),
                new NivelReferenciaResponse("BOM", "Bom", 1600.0, 2800.0, ">=", "<"),
                new NivelReferenciaResponse("EXCELENTE", "Excelente", 2800.0, null, ">=", "<=")
            )
        );
        when(tabelaRepository.findById("classificacao_cooper_12min")).thenReturn(Optional.of(documento));
        when(tabelaMapper.toDomain(documento)).thenReturn(tabela);
        when(referenciaService.extrair(eq(tabela.getRaiz()), eq(Sexo.MASCULINO), any()))
            .thenReturn(referencia);
        when(referenciaService.classificar(referencia, 2400.0)).thenReturn("BOM");
        MedicaoVo2MaxDocument medicao = medicao();
        medicao.setClassificacaoVo2(null);

        assertThat(builder.classificar(avaliacao(), cliente(), protocolo(), medicao)).isEqualTo("BOM");
    }

    @Test
    @DisplayName("prioriza classificacao persistida sem consultar a tabela")
    void priorizaClassificacaoPersistida() {
        MedicaoVo2MaxDocument medicao = medicao();
        medicao.setClassificacaoVo2("EXCELENTE");

        assertThat(builder.classificar(avaliacao(), cliente(), protocolo(), medicao))
            .isEqualTo("EXCELENTE");
        verifyNoInteractions(tabelaRepository, tabelaMapper, referenciaService);
    }

    private static AvaliacaoFisicaDocument avaliacao() {
        AvaliacaoFisicaDocument avaliacao = new AvaliacaoFisicaDocument();
        avaliacao.setId("av-1");
        avaliacao.setCreatedAt(Instant.parse("2026-11-15T10:00:00Z"));
        return avaliacao;
    }

    private static ClienteDocument cliente() {
        ClienteDocument cliente = new ClienteDocument();
        cliente.setSexo(Sexo.MASCULINO);
        cliente.setDataNascimento(LocalDate.of(1990, 5, 20));
        return cliente;
    }

    private static ProtocoloAvaliacaoDocument protocolo() {
        ProtocoloAvaliacaoDocument protocolo = new ProtocoloAvaliacaoDocument();
        protocolo.setId("protocolo_vo2max_cooper");
        protocolo.setNome("VO2max - Cooper 12 min");
        protocolo.setProtocolo(Protocolo.COOPER);
        protocolo.setTabelaClassificacaoId("classificacao_cooper_12min");
        return protocolo;
    }

    private static MedicaoVo2MaxDocument medicao() {
        MedicaoVo2MaxDocument medicao = new MedicaoVo2MaxDocument();
        medicao.setProtocolo(Protocolo.COOPER);
        medicao.setDistanciaMetros(2400);
        medicao.setTempoSegundos(720);
        medicao.setFrequenciaCardiacaBpm(174);
        medicao.setVo2MaxCalculado(42.5);
        medicao.setClassificacaoVo2("Bom");
        medicao.setFrequenciasCardiacas(List.of(
            new MedicaoVo2MaxDocument.MedicaoFrequenciaCardiacaDocument(0, 88),
            new MedicaoVo2MaxDocument.MedicaoFrequenciaCardiacaDocument(180, 128),
            new MedicaoVo2MaxDocument.MedicaoFrequenciaCardiacaDocument(360, 152),
            new MedicaoVo2MaxDocument.MedicaoFrequenciaCardiacaDocument(720, 174)
        ));
        return medicao;
    }
}


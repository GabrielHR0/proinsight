package com.prosup.proinsight.service.laudo;

import com.prosup.proinsight.api.dto.response.LaudoPdfData;
import com.prosup.proinsight.api.dto.response.NivelReferenciaResponse;
import com.prosup.proinsight.api.dto.response.ReferenciaClassificacaoResponse;
import com.prosup.proinsight.domain.enums.Protocolo;
import com.prosup.proinsight.domain.enums.Sexo;
import com.prosup.proinsight.domain.model.TabelaClassificacao;
import com.prosup.proinsight.domain.model.composite.Component;
import com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument;
import com.prosup.proinsight.infrastructure.persistence.document.ClienteDocument;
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
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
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
            new SvgChartRenderer()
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

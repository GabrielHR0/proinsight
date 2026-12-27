package com.prosup.proinsight.service.laudo;

import com.prosup.proinsight.AbstractIntegrationTest;
import com.prosup.proinsight.api.dto.response.LaudoVerificacaoResponse;
import com.prosup.proinsight.config.TenantContext;
import com.prosup.proinsight.domain.enums.Protocolo;
import com.prosup.proinsight.domain.enums.Sexo;
import com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument;
import com.prosup.proinsight.infrastructure.persistence.document.ClienteDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoBioimpedanciaDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoFuncionalDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoImcDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoVo2MaxDocument;
import com.prosup.proinsight.infrastructure.persistence.document.ProtocoloAvaliacaoDocument;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.AvaliacaoFisicaRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.ClienteRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.ProtocoloAvaliacaoRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class LaudoIntegrationIT extends AbstractIntegrationTest {

    @Autowired
    private LaudoService laudoService;
    @Autowired
    private AvaliacaoFisicaRepository avaliacaoRepository;
    @Autowired
    private ClienteRepository clienteRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ProtocoloAvaliacaoRepository protocoloRepository;

    private String avaliacaoId;
    private String clienteId;
    private String avaliadorId;
    private String protocoloId;

    @AfterEach
    void tearDown() {
        TenantContext.clear();
        if (avaliacaoId != null) {
            avaliacaoRepository.deleteById(avaliacaoId);
        }
        if (clienteId != null) {
            clienteRepository.deleteById(clienteId);
        }
        if (avaliadorId != null) {
            userRepository.deleteById(avaliadorId);
        }
        if (protocoloId != null) {
            protocoloRepository.deleteById(protocoloId);
        }
    }

    @Test
    @DisplayName("emite PDF real, persiste codigo/assinatura e detecta adulteracao na verificacao publica")
    void deveEmitirEVerificarLaudoComPersistenciaReal() {
        String academiaId = "academia-" + UUID.randomUUID();
        String suffix = UUID.randomUUID().toString().substring(0, 8);

        UserDocument avaliador = new UserDocument();
        avaliador.setUserName("Avaliador " + suffix);
        avaliador.setEmail("avaliador-" + suffix + "@proinsight.test");
        avaliador.setPassword("{noop}segredo");
        avaliador.setCref("CREF-" + suffix);
        avaliador = userRepository.save(avaliador);
        avaliadorId = avaliador.getId();

        ClienteDocument cliente = new ClienteDocument();
        cliente.setFullName("Maria Integracao");
        cliente.setEmail("maria-" + suffix + "@proinsight.test");
        cliente.setDataNascimento(LocalDate.of(1990, 5, 20));
        cliente.setSexo(Sexo.MASCULINO);
        cliente.setAcademiaId(academiaId);
        cliente.setAvaliadorId(avaliador.getId());
        cliente = clienteRepository.save(cliente);
        clienteId = cliente.getId();

        ProtocoloAvaliacaoDocument protocolo = new ProtocoloAvaliacaoDocument();
        protocolo.setNome("VO2max - Cooper 12 min");
        protocolo.setCategoria("cardiorrespiratorio");
        protocolo.setProtocolo(Protocolo.COOPER);
        protocolo.setStrategyKey("vo2max");
        protocolo.setTabelaClassificacaoId("classificacao_cooper_12min");
        protocolo = protocoloRepository.save(protocolo);
        protocoloId = protocolo.getId();

        MedicaoVo2MaxDocument medicao = new MedicaoVo2MaxDocument();
        medicao.setMedidoEm(Instant.parse("2026-11-15T10:30:00Z"));
        medicao.setProtocolo(Protocolo.COOPER);
        medicao.setDistanciaMetros(2400);
        medicao.setTempoSegundos(720);
        medicao.setFrequenciaCardiacaBpm(172);
        medicao.setPesoKg(68.4);
        medicao.setVo2MaxCalculado(42.5);
        medicao.setMetsCalculado(12.1);
        medicao.setClassificacaoVo2("Bom");
        medicao.setObservacoes("Teste realizado em esteira");

        AvaliacaoFisicaDocument avaliacao = new AvaliacaoFisicaDocument();
        avaliacao.setClienteId(cliente.getId());
        avaliacao.setAvaliadorId(avaliador.getId());
        avaliacao.setProtocoloId(protocolo.getId());
        avaliacao.setAcademiaId(academiaId);
        avaliacao.setMedicoes(List.of(medicao));
        avaliacao = avaliacaoRepository.save(avaliacao);
        avaliacaoId = avaliacao.getId();
        // @CreatedDate do Spring Data sobrescreve o valor no insert; fixamos a data
        // em um update para tornar a assercao deterministica.
        avaliacao.setCreatedAt(Instant.parse("2026-11-15T10:00:00Z"));
        avaliacao = avaliacaoRepository.save(avaliacao);

        TenantContext.setAcademiaId(academiaId);

        byte[] pdf = laudoService.gerarPdf(avaliacaoId);

        assertThat(pdf).startsWith("%PDF".getBytes(StandardCharsets.US_ASCII));
        assertThat(pdf.length).isGreaterThan(4_000);

        AvaliacaoFisicaDocument emitida = avaliacaoRepository.findById(avaliacaoId).orElseThrow();
        assertThat(emitida.getVerificationCode()).isNotBlank().hasSize(24);
        assertThat(emitida.getLaudoSignature()).matches("[0-9a-f]{64}");
        assertThat(emitida.getLaudoEmitidoEm()).isNotNull();

        String codigo = emitida.getVerificationCode();
        TenantContext.clear();
        TenantContext.setInHttpRequest(true);

        LaudoVerificacaoResponse verificacao = laudoService.verificar(codigo);

        assertThat(verificacao.integro()).isTrue();
        assertThat(verificacao.clienteNome()).isEqualTo("Maria Integracao");
        assertThat(verificacao.protocoloNome()).isEqualTo("VO2max - Cooper 12 min");
        assertThat(verificacao.tipo()).isEqualTo("Avaliacao cardiorrespiratoria");
        assertThat(verificacao.unidade()).isEqualTo("mL/kg/min");
        assertThat(verificacao.valor()).isEqualTo(42.5);
        assertThat(verificacao.classificacao()).isEqualTo("Bom");
        assertThat(verificacao.avaliadorNome()).isEqualTo(avaliador.getUserName());
        assertThat(verificacao.avaliadorCref()).isEqualTo(avaliador.getCref());
        assertThat(verificacao.dataAvaliacao()).isEqualTo("15/11/2026");
        assertThat(verificacao.emitidoEm()).isNotBlank();

        TenantContext.clear();
        TenantContext.setAcademiaId(academiaId);

        byte[] segundoPdf = laudoService.gerarPdf(avaliacaoId);
        assertThat(segundoPdf).startsWith("%PDF".getBytes(StandardCharsets.US_ASCII));
        AvaliacaoFisicaDocument reemitida = avaliacaoRepository.findById(avaliacaoId).orElseThrow();
        assertThat(reemitida.getVerificationCode()).isEqualTo(codigo);
        assertThat(reemitida.getLaudoSignature()).isEqualTo(emitida.getLaudoSignature());

        MedicaoVo2MaxDocument medicaoAdulterada =
            (MedicaoVo2MaxDocument) reemitida.getMedicoes().get(0);
        medicaoAdulterada.setVo2MaxCalculado(99.9);
        reemitida.setMedicoes(List.of(medicaoAdulterada));
        avaliacaoRepository.save(reemitida);

        LaudoVerificacaoResponse adulterada = laudoService.verificar(codigo);
        assertThat(adulterada.integro()).isFalse();
        assertThat(adulterada.valor()).isEqualTo(99.9);
    }

    @Test
    @DisplayName("emite PDF do laudo IMC com template dedicado e unidade kg/m2")
    void deveEmitirLaudoImcComTemplateDedicado() {
        String academiaId = "academia-" + UUID.randomUUID();
        String suffix = UUID.randomUUID().toString().substring(0, 8);

        UserDocument avaliador = new UserDocument();
        avaliador.setUserName("Avaliador IMC " + suffix);
        avaliador.setEmail("avaliador-imc-" + suffix + "@proinsight.test");
        avaliador.setPassword("{noop}segredo");
        avaliador.setCref("CREF-" + suffix);
        avaliador = userRepository.save(avaliador);
        avaliadorId = avaliador.getId();

        ClienteDocument cliente = new ClienteDocument();
        cliente.setFullName("Joao IMC");
        cliente.setEmail("joao-imc-" + suffix + "@proinsight.test");
        cliente.setDataNascimento(LocalDate.of(1985, 3, 12));
        cliente.setSexo(Sexo.MASCULINO);
        cliente.setAcademiaId(academiaId);
        cliente.setAvaliadorId(avaliador.getId());
        cliente = clienteRepository.save(cliente);
        clienteId = cliente.getId();

        ProtocoloAvaliacaoDocument protocolo = new ProtocoloAvaliacaoDocument();
        protocolo.setNome("IMC - OMS");
        protocolo.setCategoria("antropometrico");
        protocolo.setProtocolo(Protocolo.IMC);
        protocolo.setStrategyKey("imc");
        protocolo.setTabelaClassificacaoId("classificacao_imc_oms");
        protocolo = protocoloRepository.save(protocolo);
        protocoloId = protocolo.getId();

        MedicaoImcDocument medicao = new MedicaoImcDocument();
        medicao.setMedidoEm(Instant.parse("2026-11-20T09:00:00Z"));
        medicao.setMassaCorporalGramas(82_400);
        medicao.setAlturaCm(178);
        medicao.setImcCalculado(26.0);
        medicao.setClassificacaoImc("SOBREPESO");
        medicao.setObservacoes("Avaliacao antropometrica de rotina");

        AvaliacaoFisicaDocument avaliacao = new AvaliacaoFisicaDocument();
        avaliacao.setClienteId(cliente.getId());
        avaliacao.setAvaliadorId(avaliador.getId());
        avaliacao.setProtocoloId(protocolo.getId());
        avaliacao.setAcademiaId(academiaId);
        avaliacao.setMedicoes(List.of(medicao));
        avaliacao = avaliacaoRepository.save(avaliacao);
        avaliacaoId = avaliacao.getId();
        avaliacao.setCreatedAt(Instant.parse("2026-11-20T09:00:00Z"));
        avaliacao = avaliacaoRepository.save(avaliacao);

        TenantContext.setAcademiaId(academiaId);

        byte[] pdf = laudoService.gerarPdf(avaliacaoId);

        assertThat(pdf).startsWith("%PDF".getBytes(StandardCharsets.US_ASCII));
        assertThat(pdf.length).isGreaterThan(4_000);

        AvaliacaoFisicaDocument emitida = avaliacaoRepository.findById(avaliacaoId).orElseThrow();
        assertThat(emitida.getVerificationCode()).isNotBlank();

        LaudoVerificacaoResponse verificacao = laudoService.verificar(emitida.getVerificationCode());
        assertThat(verificacao.integro()).isTrue();
        assertThat(verificacao.tipo()).isEqualTo("Indice de Massa Corporal");
        assertThat(verificacao.unidade()).isEqualTo("kg/m²");
        assertThat(verificacao.valor()).isEqualTo(26.0);
        assertThat(verificacao.classificacao()).isEqualTo("SOBREPESO");
    }

    @Test
    @DisplayName("emite PDF do laudo de bioimpedancia com template dedicado e percentual de gordura")
    void deveEmitirLaudoBioimpedanciaComTemplateDedicado() {
        String academiaId = "academia-" + UUID.randomUUID();
        String suffix = UUID.randomUUID().toString().substring(0, 8);

        UserDocument avaliador = new UserDocument();
        avaliador.setUserName("Avaliador Bio " + suffix);
        avaliador.setEmail("avaliador-bio-" + suffix + "@proinsight.test");
        avaliador.setPassword("{noop}segredo");
        avaliador.setCref("CREF-" + suffix);
        avaliador = userRepository.save(avaliador);
        avaliadorId = avaliador.getId();

        ClienteDocument cliente = new ClienteDocument();
        cliente.setFullName("Joao Bioimpedancia");
        cliente.setEmail("joao-bio-" + suffix + "@proinsight.test");
        cliente.setDataNascimento(LocalDate.of(1990, 5, 20));
        cliente.setSexo(Sexo.MASCULINO);
        cliente.setAcademiaId(academiaId);
        cliente.setAvaliadorId(avaliador.getId());
        cliente = clienteRepository.save(cliente);
        clienteId = cliente.getId();

        ProtocoloAvaliacaoDocument protocolo = new ProtocoloAvaliacaoDocument();
        protocolo.setNome("Bioimpedancia");
        protocolo.setCategoria("bioimpedancia");
        protocolo.setProtocolo(Protocolo.BIOIMPEDANCIA);
        protocolo.setTabelaClassificacaoId("classificacao_gordura_corporal");
        protocolo = protocoloRepository.save(protocolo);
        protocoloId = protocolo.getId();

        MedicaoBioimpedanciaDocument medicao = new MedicaoBioimpedanciaDocument();
        medicao.setMedidoEm(Instant.parse("2026-11-20T09:00:00Z"));
        medicao.setPesoKg(72.4);
        medicao.setAlturaCm(170);
        medicao.setPercentualGordura(28.5);
        medicao.setMassaMagraKg(51.8);
        medicao.setMassaGordaKg(20.6);
        medicao.setAguaCorporalPercentual(55.0);
        medicao.setGorduraVisceral(9.0);
        medicao.setTmbKcal(1600.0);
        medicao.setIdadeMetabolica(33);
        medicao.setObservacoes("Avaliacao de composicao corporal em jejum");

        AvaliacaoFisicaDocument avaliacao = new AvaliacaoFisicaDocument();
        avaliacao.setClienteId(cliente.getId());
        avaliacao.setAvaliadorId(avaliador.getId());
        avaliacao.setProtocoloId(protocolo.getId());
        avaliacao.setAcademiaId(academiaId);
        avaliacao.setMedicoes(List.of(medicao));
        avaliacao = avaliacaoRepository.save(avaliacao);
        avaliacaoId = avaliacao.getId();
        avaliacao.setCreatedAt(Instant.parse("2026-11-20T09:00:00Z"));
        avaliacao = avaliacaoRepository.save(avaliacao);

        TenantContext.setAcademiaId(academiaId);

        byte[] pdf = laudoService.gerarPdf(avaliacaoId);

        assertThat(pdf).startsWith("%PDF".getBytes(StandardCharsets.US_ASCII));
        assertThat(pdf.length).isGreaterThan(4_000);

        AvaliacaoFisicaDocument emitida = avaliacaoRepository.findById(avaliacaoId).orElseThrow();
        assertThat(emitida.getVerificationCode()).isNotBlank();

        LaudoVerificacaoResponse verificacao = laudoService.verificar(emitida.getVerificationCode());
        assertThat(verificacao.integro()).isTrue();
        assertThat(verificacao.tipo()).isEqualTo("Composicao corporal por bioimpedancia");
        assertThat(verificacao.unidade()).isEqualTo("%");
        assertThat(verificacao.valor()).isEqualTo(28.5);
    }

    @Test
    @DisplayName("emite PDF do laudo de esteira incremental com template dedicado e VO2 maximo")
    void deveEmitirLaudoEsteiraIncrementalComTemplateDedicado() {
        String academiaId = "academia-" + UUID.randomUUID();
        String suffix = UUID.randomUUID().toString().substring(0, 8);

        UserDocument avaliador = new UserDocument();
        avaliador.setUserName("Avaliador Esteira " + suffix);
        avaliador.setEmail("avaliador-esteira-" + suffix + "@proinsight.test");
        avaliador.setPassword("{noop}segredo");
        avaliador.setCref("CREF-" + suffix);
        avaliador = userRepository.save(avaliador);
        avaliadorId = avaliador.getId();

        ClienteDocument cliente = new ClienteDocument();
        cliente.setFullName("Joao Esteira");
        cliente.setEmail("joao-esteira-" + suffix + "@proinsight.test");
        cliente.setDataNascimento(LocalDate.of(1990, 5, 20));
        cliente.setSexo(Sexo.MASCULINO);
        cliente.setAcademiaId(academiaId);
        cliente.setAvaliadorId(avaliador.getId());
        cliente = clienteRepository.save(cliente);
        clienteId = cliente.getId();

        ProtocoloAvaliacaoDocument protocolo = new ProtocoloAvaliacaoDocument();
        protocolo.setNome("Esteira Incremental");
        protocolo.setCategoria("cardiorrespiratorio");
        protocolo.setProtocolo(Protocolo.ESTEIRA_INCREMENTAL);
        protocolo.setStrategyKey("vo2max_esteira_incremental");
        protocolo.setTabelaClassificacaoId("classificacao_esteira_incremental");
        protocolo = protocoloRepository.save(protocolo);
        protocoloId = protocolo.getId();

        MedicaoVo2MaxDocument medicao = new MedicaoVo2MaxDocument();
        medicao.setMedidoEm(Instant.parse("2026-11-22T09:00:00Z"));
        medicao.setProtocolo(Protocolo.ESTEIRA_INCREMENTAL);
        medicao.setTempoSegundos(720);
        medicao.setVelocidadeKmh(10.5);
        medicao.setInclinacaoPercent(4.0);
        medicao.setFrequenciaCardiacaBpm(176);
        medicao.setPesoKg(68.4);
        medicao.setVo2MaxCalculado(42.5);
        medicao.setMetsCalculado(12.1);
        medicao.setClassificacaoVo2("BOM");
        medicao.setFrequenciasCardiacas(List.of(
            new MedicaoVo2MaxDocument.MedicaoFrequenciaCardiacaDocument(0, 90),
            new MedicaoVo2MaxDocument.MedicaoFrequenciaCardiacaDocument(240, 132),
            new MedicaoVo2MaxDocument.MedicaoFrequenciaCardiacaDocument(480, 158),
            new MedicaoVo2MaxDocument.MedicaoFrequenciaCardiacaDocument(720, 176)
        ));
        medicao.setObservacoes("Teste incremental em esteira");

        AvaliacaoFisicaDocument avaliacao = new AvaliacaoFisicaDocument();
        avaliacao.setClienteId(cliente.getId());
        avaliacao.setAvaliadorId(avaliador.getId());
        avaliacao.setProtocoloId(protocolo.getId());
        avaliacao.setAcademiaId(academiaId);
        avaliacao.setMedicoes(List.of(medicao));
        avaliacao = avaliacaoRepository.save(avaliacao);
        avaliacaoId = avaliacao.getId();
        avaliacao.setCreatedAt(Instant.parse("2026-11-22T09:00:00Z"));
        avaliacao = avaliacaoRepository.save(avaliacao);

        TenantContext.setAcademiaId(academiaId);

        byte[] pdf = laudoService.gerarPdf(avaliacaoId);

        assertThat(pdf).startsWith("%PDF".getBytes(StandardCharsets.US_ASCII));
        assertThat(pdf.length).isGreaterThan(4_000);

        AvaliacaoFisicaDocument emitida = avaliacaoRepository.findById(avaliacaoId).orElseThrow();
        assertThat(emitida.getVerificationCode()).isNotBlank();

        LaudoVerificacaoResponse verificacao = laudoService.verificar(emitida.getVerificationCode());
        assertThat(verificacao.integro()).isTrue();
        assertThat(verificacao.tipo()).isEqualTo("Avaliacao cardiorrespiratoria");
        assertThat(verificacao.unidade()).isEqualTo("mL/kg/min");
        assertThat(verificacao.valor()).isEqualTo(42.5);
        assertThat(verificacao.classificacao()).isEqualTo("BOM");
    }

    @Test
    @DisplayName("emite PDF do laudo funcional Fullerton com template dedicado e percentil medio")
    void deveEmitirLaudoFullertonComTemplateDedicado() {
        String academiaId = "academia-" + UUID.randomUUID();
        String suffix = UUID.randomUUID().toString().substring(0, 8);

        UserDocument avaliador = new UserDocument();
        avaliador.setUserName("Avaliador Fullerton " + suffix);
        avaliador.setEmail("avaliador-fullerton-" + suffix + "@proinsight.test");
        avaliador.setPassword("{noop}segredo");
        avaliador.setCref("CREF-" + suffix);
        avaliador = userRepository.save(avaliador);
        avaliadorId = avaliador.getId();

        ClienteDocument cliente = new ClienteDocument();
        cliente.setFullName("Maria Fullerton");
        cliente.setEmail("maria-fullerton-" + suffix + "@proinsight.test");
        cliente.setDataNascimento(LocalDate.of(1958, 5, 20));
        cliente.setSexo(Sexo.FEMININO);
        cliente.setAcademiaId(academiaId);
        cliente.setAvaliadorId(avaliador.getId());
        cliente = clienteRepository.save(cliente);
        clienteId = cliente.getId();

        ProtocoloAvaliacaoDocument protocolo = new ProtocoloAvaliacaoDocument();
        protocolo.setNome("Avaliação Funcional do Idoso (Fullerton)");
        protocolo.setCategoria("funcional");
        protocolo.setProtocolo(Protocolo.AVALIACAO_FUNCIONAL_IDOSO);
        protocolo.setStrategyKey("avaliacao_funcional_idoso");
        protocolo = protocoloRepository.save(protocolo);
        protocoloId = protocolo.getId();

        MedicaoFuncionalDocument medicao = new MedicaoFuncionalDocument();
        medicao.setMedidoEm(Instant.parse("2026-11-22T09:00:00Z"));
        medicao.setSentarLevantar30s(15.0);
        medicao.setFlexaoCotovelo30s(12.0);
        medicao.setMarchaEstacionaria2Min(90.0);
        medicao.setSentarAlcancarPes(-1.0);
        medicao.setAlcancarCostas(2.0);
        medicao.setLevantarCaminhar25m(6.8);
        Map<String, Integer> percentis = new LinkedHashMap<>();
        percentis.put("SENTAR_LEVANTAR_30S", 80);
        percentis.put("FLEXAO_COTOVELO_30S", 62);
        percentis.put("MARCHA_ESTACIONARIA_2MIN", 45);
        percentis.put("SENTAR_ALCANCAR_PES", 20);
        percentis.put("ALCANCAR_COSTAS", null);
        percentis.put("LEVANTAR_CAMINHAR_2M5", 75);
        medicao.setPercentis(percentis);
        medicao.setObservacoes("Bateria aplicada sem intercorrencias");

        AvaliacaoFisicaDocument avaliacao = new AvaliacaoFisicaDocument();
        avaliacao.setClienteId(cliente.getId());
        avaliacao.setAvaliadorId(avaliador.getId());
        avaliacao.setProtocoloId(protocolo.getId());
        avaliacao.setAcademiaId(academiaId);
        avaliacao.setMedicoes(List.of(medicao));
        avaliacao = avaliacaoRepository.save(avaliacao);
        avaliacaoId = avaliacao.getId();
        avaliacao.setCreatedAt(Instant.parse("2026-11-22T09:00:00Z"));
        avaliacao = avaliacaoRepository.save(avaliacao);

        TenantContext.setAcademiaId(academiaId);

        byte[] pdf = laudoService.gerarPdf(avaliacaoId);

        assertThat(pdf).startsWith("%PDF".getBytes(StandardCharsets.US_ASCII));
        assertThat(pdf.length).isGreaterThan(4_000);

        AvaliacaoFisicaDocument emitida = avaliacaoRepository.findById(avaliacaoId).orElseThrow();
        assertThat(emitida.getVerificationCode()).isNotBlank();

        LaudoVerificacaoResponse verificacao = laudoService.verificar(emitida.getVerificationCode());
        assertThat(verificacao.integro()).isTrue();
        assertThat(verificacao.tipo()).isEqualTo("Avaliacao funcional do idoso");
        assertThat(verificacao.unidade()).isEqualTo("percentil médio");
        assertThat(verificacao.valor()).isEqualTo(56.4);
        assertThat(verificacao.classificacao()).isEqualTo("NORMAL");
    }
}

package com.prosup.proinsight.service.laudo;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prosup.proinsight.api.dto.response.LaudoPdfData;
import com.prosup.proinsight.api.dto.response.LaudoVerificacaoResponse;
import com.prosup.proinsight.config.TenantContext;
import com.prosup.proinsight.domain.model.ClassificacaoLegivel;
import com.prosup.proinsight.domain.model.PercentilFaixa;
import com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument;
import com.prosup.proinsight.infrastructure.persistence.document.ClienteDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoBioimpedanciaDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoFuncionalDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoImcDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoVo2MaxDocument;
import com.prosup.proinsight.infrastructure.persistence.document.ProtocoloAvaliacaoDocument;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.AvaliacaoFisicaRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.ClienteRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.ProtocoloAvaliacaoRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import com.prosup.proinsight.service.ClienteService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Objects;

@Service
public class LaudoService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter DATA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");

    private final AvaliacaoFisicaRepository avaliacaoRepository;
    private final ClienteRepository clienteRepository;
    private final UserRepository userRepository;
    private final ProtocoloAvaliacaoRepository protocoloRepository;
    private final ClienteService clienteService;
    private final TemplateEngine templateEngine;
    private final QrCodeService qrCodeService;
    private final LaudoPdfRenderer pdfRenderer;
    private final LaudoVisualBuilder visualBuilder;
    private final ObjectMapper objectMapper;
    private final String verificationBaseUrl;
    private final String signatureSecret;

    public LaudoService(AvaliacaoFisicaRepository avaliacaoRepository,
                        ClienteRepository clienteRepository,
                        UserRepository userRepository,
                        ProtocoloAvaliacaoRepository protocoloRepository,
                        ClienteService clienteService,
                        TemplateEngine templateEngine,
                        QrCodeService qrCodeService,
                        LaudoPdfRenderer pdfRenderer,
                        LaudoVisualBuilder visualBuilder,
                        ObjectMapper objectMapper,
                        @Value("${app.laudo.verification-base-url:http://localhost:5173/v}") String verificationBaseUrl,
                        @Value("${app.laudo.signature-secret:}") String signatureSecret) {
        this.avaliacaoRepository = avaliacaoRepository;
        this.clienteRepository = clienteRepository;
        this.userRepository = userRepository;
        this.protocoloRepository = protocoloRepository;
        this.clienteService = clienteService;
        this.templateEngine = templateEngine;
        this.qrCodeService = qrCodeService;
        this.pdfRenderer = pdfRenderer;
        this.visualBuilder = visualBuilder;
        this.objectMapper = objectMapper;
        this.verificationBaseUrl = verificationBaseUrl;
        this.signatureSecret = signatureSecret;
    }

    public byte[] gerarPdf(String avaliacaoId) {
        AvaliacaoFisicaDocument avaliacao = buscarAutorizada(avaliacaoId);
        ClienteDocument cliente = clienteService.validarAcessoCliente(avaliacao.getClienteId());
        UserDocument avaliador = userRepository.findById(avaliacao.getAvaliadorId()).orElse(null);
        ProtocoloAvaliacaoDocument protocolo = avaliacao.getProtocoloId() != null
            ? protocoloRepository.findById(avaliacao.getProtocoloId()).orElse(null)
            : null;

        String codigo = garantirCodigo(avaliacao);
        LaudoPdfData dados = montarDados(avaliacao, cliente, avaliador, protocolo, codigo);

        Context context = new Context(PT_BR);
        context.setVariable("laudo", dados);
        String template = dados.visual() != null && dados.visual().template() != null
            ? dados.visual().template()
            : "laudo";
        String html = templateEngine.process(template, context);
        return pdfRenderer.render(html);
    }

    public LaudoVerificacaoResponse verificar(String codigo) {
        if (codigo == null || codigo.isBlank()) {
            throw new NoSuchElementException("Laudo nao encontrado");
        }
        return TenantContext.withoutAcademiaScoping(() -> verificarPublico(codigo.strip()));
    }

    private LaudoVerificacaoResponse verificarPublico(String codigo) {
        AvaliacaoFisicaDocument avaliacao = avaliacaoRepository.findByVerificationCode(codigo)
            .orElseThrow(() -> new NoSuchElementException("Laudo nao encontrado"));
        ClienteDocument cliente = clienteRepository.findById(avaliacao.getClienteId()).orElse(null);
        UserDocument avaliador = avaliacao.getAvaliadorId() != null
            ? userRepository.findById(avaliacao.getAvaliadorId()).orElse(null)
            : null;
        ProtocoloAvaliacaoDocument protocolo = avaliacao.getProtocoloId() != null
            ? protocoloRepository.findById(avaliacao.getProtocoloId()).orElse(null)
            : null;

        MedicaoDocument medicao = primeiraMedicao(avaliacao);
        boolean integro = avaliacao.getLaudoSignature() != null
            && MessageDigest.isEqual(
                avaliacao.getLaudoSignature().getBytes(StandardCharsets.UTF_8),
                assinar(avaliacao, avaliacao.getVerificationCode()).getBytes(StandardCharsets.UTF_8));
        String classificacao = classificacaoPrincipal(medicao);
        if (classificacao == null && visualBuilder != null) {
            classificacao = visualBuilder.classificar(avaliacao, cliente, protocolo, medicao);
        }
        Instant emissao = avaliacao.getLaudoEmitidoEm() != null
            ? avaliacao.getLaudoEmitidoEm()
            : avaliacao.getCreatedAt();

        return new LaudoVerificacaoResponse(
            avaliacao.getVerificationCode(),
            cliente != null ? cliente.getFullName() : null,
            protocolo != null ? protocolo.getNome() : avaliacao.getProtocoloId(),
            formatarData(avaliacao.getCreatedAt()),
            tipoLabel(medicao),
            valorPrincipal(medicao),
            unidadePrincipal(medicao),
            classificacao,
            avaliador != null ? avaliador.getUserName() : null,
            avaliador != null ? avaliador.getCref() : null,
            formatarDataHora(emissao),
            avaliacao.getLaudoSignature(),
            integro
        );
    }

    private AvaliacaoFisicaDocument buscarAutorizada(String avaliacaoId) {
        String tenantId = TenantContext.getAcademiaId();
        if (TenantContext.isInHttpRequest() && (tenantId == null || tenantId.isBlank())) {
            throw new AccessDeniedException("Acesso ao laudo exige X-Academia-Id");
        }
        AvaliacaoFisicaDocument avaliacao = avaliacaoRepository.findById(avaliacaoId)
            .orElseThrow(() -> new NoSuchElementException("Avaliacao nao encontrada: " + avaliacaoId));
        if (tenantId != null && !tenantId.isBlank()
                && avaliacao.getAcademiaId() != null
                && !tenantId.equals(avaliacao.getAcademiaId())) {
            throw new AccessDeniedException("Avaliacao nao pertence a academia do contexto");
        }
        ClienteDocument cliente = clienteService.validarAcessoCliente(avaliacao.getClienteId());
        if (tenantId != null && !tenantId.isBlank()
                && cliente.getAcademiaId() != null
                && !tenantId.equals(cliente.getAcademiaId())) {
            throw new AccessDeniedException("Cliente nao pertence a academia do contexto");
        }
        return avaliacao;
    }

    private synchronized String garantirCodigo(AvaliacaoFisicaDocument avaliacao) {
        if (avaliacao.getVerificationCode() != null && !avaliacao.getVerificationCode().isBlank()) {
            boolean alterada = false;
            if (avaliacao.getLaudoSignature() == null || avaliacao.getLaudoSignature().isBlank()) {
                avaliacao.setLaudoSignature(assinar(avaliacao, avaliacao.getVerificationCode()));
                alterada = true;
            }
            if (avaliacao.getLaudoEmitidoEm() == null) {
                avaliacao.setLaudoEmitidoEm(Instant.now());
                alterada = true;
            }
            if (alterada) {
                avaliacaoRepository.save(avaliacao);
            }
            return avaliacao.getVerificationCode();
        }

        byte[] bytes = new byte[18];
        RANDOM.nextBytes(bytes);
        String codigo = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        avaliacao.setVerificationCode(codigo);
        avaliacao.setLaudoEmitidoEm(Instant.now());
        avaliacao.setLaudoSignature(assinar(avaliacao, codigo));
        avaliacaoRepository.save(avaliacao);
        return codigo;
    }

    private String assinar(AvaliacaoFisicaDocument avaliacao, String codigo) {
        String payload = String.join("|",
            nullSafe(avaliacao.getId()),
            nullSafe(avaliacao.getClienteId()),
            nullSafe(avaliacao.getAvaliadorId()),
            nullSafe(avaliacao.getProtocoloId()),
            avaliacao.getCreatedAt() != null ? avaliacao.getCreatedAt().toString() : "",
            nullSafe(codigo),
            medicoesJson(avaliacao)
        );
        try {
            if (signatureSecret == null || signatureSecret.isBlank()) {
                return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(payload.getBytes(StandardCharsets.UTF_8)));
            }
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signatureSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("Nao foi possivel assinar o laudo", ex);
        }
    }

    private String medicoesJson(AvaliacaoFisicaDocument avaliacao) {
        try {
            return objectMapper.writeValueAsString(avaliacao.getMedicoes());
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Nao foi possivel serializar as medicoes do laudo", ex);
        }
    }

    private LaudoPdfData montarDados(AvaliacaoFisicaDocument avaliacao,
                                     ClienteDocument cliente,
                                     UserDocument avaliador,
                                     ProtocoloAvaliacaoDocument protocolo,
                                     String codigo) {
        MedicaoDocument medicao = primeiraMedicao(avaliacao);
        String url = normalizarBaseUrl(verificationBaseUrl) + "/" + codigo;
        LaudoPdfData.Visual visual = visualBuilder.construir(avaliacao, cliente, protocolo, medicao);
        String classificacao = classificacaoPrincipal(medicao);
        if (classificacao == null) {
            classificacao = codigoFaixaAtual(visual);
        }
        return new LaudoPdfData(
            codigo,
            cliente != null ? cliente.getFullName() : "-",
            formatarNascimento(cliente != null ? cliente.getDataNascimento() : null),
            formatarData(avaliacao.getCreatedAt()),
            protocolo != null ? protocolo.getNome() : nullSafe(avaliacao.getProtocoloId()),
            tipoLabel(medicao),
            valorFormatado(valorPrincipal(medicao)),
            unidadePrincipal(medicao),
            classificacao,
            montarMedidas(medicao),
            medicao != null ? medicao.getObservacoes() : null,
            avaliador != null ? avaliador.getUserName() : null,
            avaliador != null ? avaliador.getCref() : null,
            avaliacao.getLaudoSignature(),
            formatarDataHora(avaliacao.getLaudoEmitidoEm()),
            qrCodeService.gerarDataUri(url),
            url,
            visual
        );
    }

    private static MedicaoDocument primeiraMedicao(AvaliacaoFisicaDocument avaliacao) {
        return avaliacao.getMedicoes() == null || avaliacao.getMedicoes().isEmpty()
            ? null
            : avaliacao.getMedicoes().get(0);
    }

    private static List<LaudoPdfData.Medida> montarMedidas(MedicaoDocument medicao) {
        List<LaudoPdfData.Medida> medidas = new ArrayList<>();
        if (medicao instanceof MedicaoVo2MaxDocument vo2) {
            adicionar(medidas, "VO2 máximo", formatarValor(vo2.getVo2MaxCalculado(), " mL/kg/min"));
            adicionar(medidas, "METs", formatarValor(vo2.getMetsCalculado(), ""));
            adicionar(medidas, "Distância", formatarValor(vo2.getDistanciaMetros(), " m"));
            adicionar(medidas, "Tempo", formatarValor(vo2.getTempoSegundos(), " s"));
            adicionar(medidas, "Velocidade final", formatarValor(vo2.getVelocidadeKmh(), " km/h"));
            adicionar(medidas, "Inclinação final", formatarValor(vo2.getInclinacaoPercent(), " %"));
            adicionar(medidas, "Frequência cardíaca final", formatarValor(vo2.getFrequenciaCardiacaBpm(), " bpm"));
            adicionar(medidas, "Peso", formatarValor(vo2.getPesoKg(), " kg"));
        } else if (medicao instanceof MedicaoImcDocument imc) {
            adicionar(medidas, "Peso", formatarValor(imc.getPesoKg(), " kg"));
            adicionar(medidas, "Altura", formatarValor(imc.getAlturaCm(), " cm"));
            adicionar(medidas, "IMC", formatarValor(imc.getImcCalculado(), " kg/m²"));
            adicionar(medidas, "Classificação", ClassificacaoLegivel.humanizar(imc.getClassificacaoImc()));
        } else if (medicao instanceof MedicaoBioimpedanciaDocument bio) {
            adicionar(medidas, "Peso", formatarValor(bio.getPesoKg(), " kg"));
            adicionar(medidas, "Altura", formatarValor(bio.getAlturaCm(), " cm"));
            adicionar(medidas, "Percentual de gordura", formatarValor(bio.getPercentualGordura(), " %"));
            adicionar(medidas, "Massa magra", formatarValor(bio.getMassaMagraKg(), " kg"));
            adicionar(medidas, "Massa gorda", formatarValor(bio.getMassaGordaKg(), " kg"));
            if (bio.getPesoKg() != null && bio.getAlturaCm() != null && bio.getAlturaCm() > 0) {
                double metros = bio.getAlturaCm() / 100.0;
                adicionar(medidas, "IMC", formatarValor(bio.getPesoKg() / (metros * metros), " kg/m²"));
            }
            adicionar(medidas, "Água corporal", formatarValor(bio.getAguaCorporalPercentual(), " %"));
            adicionar(medidas, "Gordura visceral", formatarValor(bio.getGorduraVisceral(), ""));
            adicionar(medidas, "TMB", formatarValor(bio.getTmbKcal(), " kcal"));
            adicionar(medidas, "Idade metabólica", formatarValor(bio.getIdadeMetabolica(), " anos"));
        } else if (medicao instanceof MedicaoFuncionalDocument funcional) {
            adicionar(medidas, "Sentar e levantar 30s", formatarValor(funcional.getSentarLevantar30s(), " rep"));
            adicionar(medidas, "Flexão de cotovelo 30s", formatarValor(funcional.getFlexaoCotovelo30s(), " rep"));
            adicionar(medidas, "Marcha estacionária 2min", formatarValor(funcional.getMarchaEstacionaria2Min(), " passos"));
            adicionar(medidas, "Sentar e alcançar os pés", formatarValor(funcional.getSentarAlcancarPes(), " cm"));
            adicionar(medidas, "Alcançar as costas", formatarValor(funcional.getAlcancarCostas(), " cm"));
            adicionar(medidas, "Levantar e caminhar 2,5m", formatarValor(funcional.getLevantarCaminhar25m(), " s"));
            if (funcional.getPercentis() != null) {
                funcional.getPercentis().forEach((teste, percentil) ->
                    adicionar(medidas, "Percentil - " + teste, percentil != null ? percentil + "º" : null));
            }
        }
        return medidas;
    }

    private static void adicionar(List<LaudoPdfData.Medida> medidas, String rotulo, String valor) {
        if (valor != null && !valor.isBlank()) {
            medidas.add(new LaudoPdfData.Medida(rotulo, valor));
        }
    }

    static Double valorPrincipal(MedicaoDocument medicao) {
        if (medicao instanceof MedicaoVo2MaxDocument vo2) {
            return vo2.getVo2MaxCalculado();
        }
        if (medicao instanceof MedicaoImcDocument imc) {
            return imc.getImcCalculado();
        }
        if (medicao instanceof MedicaoBioimpedanciaDocument bio) {
            return bio.getPercentualGordura();
        }
        if (medicao instanceof MedicaoFuncionalDocument funcional) {
            return mediaPercentis(funcional);
        }
        return null;
    }

    static String unidadePrincipal(MedicaoDocument medicao) {
        if (medicao instanceof MedicaoVo2MaxDocument) {
            return "mL/kg/min";
        }
        if (medicao instanceof MedicaoImcDocument) {
            return "kg/m²";
        }
        if (medicao instanceof MedicaoBioimpedanciaDocument) {
            return "%";
        }
        if (medicao instanceof MedicaoFuncionalDocument) {
            return "percentil médio";
        }
        return null;
    }

    static String classificacaoPrincipal(MedicaoDocument medicao) {
        if (medicao instanceof MedicaoVo2MaxDocument vo2) {
            return vo2.getClassificacaoVo2();
        }
        if (medicao instanceof MedicaoImcDocument imc) {
            return imc.getClassificacaoImc();
        }
        if (medicao instanceof MedicaoBioimpedanciaDocument bio) {
            return bio.getClassificacaoBioimpedancia();
        }
        if (medicao instanceof MedicaoFuncionalDocument funcional) {
            return PercentilFaixa.classificar(mediaPercentis(funcional));
        }
        return null;
    }

    private static String codigoFaixaAtual(LaudoPdfData.Visual visual) {
        if (visual == null || visual.referencia() == null || visual.referencia().faixas() == null) {
            return null;
        }
        return visual.referencia().faixas().stream()
            .filter(LaudoPdfData.Faixa::atual)
            .map(LaudoPdfData.Faixa::codigo)
            .filter(codigo -> codigo != null && !codigo.isBlank())
            .findFirst()
            .orElse(null);
    }

    static Double mediaPercentis(MedicaoFuncionalDocument funcional) {
        if (funcional.getPercentis() == null || funcional.getPercentis().isEmpty()) {
            return null;
        }
        double soma = 0;
        int total = 0;
        for (Integer valor : funcional.getPercentis().values()) {
            if (valor != null) {
                soma += valor;
                total++;
            }
        }
        return total == 0 ? null : soma / total;
    }

    private static String tipoLabel(MedicaoDocument medicao) {
        if (medicao == null || medicao.getTipo() == null) {
            return "Avaliacao fisica";
        }
        return switch (medicao.getTipo()) {
            case VO2_MAX -> "Avaliacao cardiorrespiratoria";
            case IMC -> "Indice de Massa Corporal";
            case BIOIMPEDANCIA -> "Composicao corporal por bioimpedancia";
            case FUNCIONAL -> "Avaliacao funcional do idoso";
        };
    }

    private static String valorFormatado(Double valor) {
        return valor == null ? "-" : String.format(PT_BR, "%.1f", valor);
    }

    private static String formatarValor(Number valor, String sufixo) {
        if (valor == null) {
            return null;
        }
        String numero;
        if (valor instanceof Integer || valor instanceof Long) {
            numero = String.valueOf(valor.longValue());
        } else {
            numero = String.format(PT_BR, "%.1f", valor.doubleValue());
        }
        return numero + sufixo;
    }

    private static String formatarData(Instant instante) {
        return instante == null ? "-" : DATA.format(instante.atZone(ZoneId.systemDefault()));
    }

    private static String formatarDataHora(Instant instante) {
        return instante == null ? "-" : DATA_HORA.format(instante.atZone(ZoneId.systemDefault()));
    }

    private static String formatarNascimento(LocalDate data) {
        return data == null ? "-" : DATA.format(data);
    }

    private static String normalizarBaseUrl(String base) {
        String valor = base == null || base.isBlank() ? "http://localhost:5173/v" : base;
        return valor.endsWith("/") ? valor.substring(0, valor.length() - 1) : valor;
    }

    private static String nullSafe(String valor) {
        return Objects.requireNonNullElse(valor, "");
    }
}

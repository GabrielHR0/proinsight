package com.prosup.proinsight.infrastructure.persistence.mapper;

import com.prosup.proinsight.domain.enums.MedicaoTipo;
import com.prosup.proinsight.domain.enums.Protocolo;
import com.prosup.proinsight.domain.enums.TesteFuncionalTipo;
import com.prosup.proinsight.domain.model.Medicao;
import com.prosup.proinsight.domain.model.AvaliacaoFisica;
import com.prosup.proinsight.domain.model.MedicaoBioimpedancia;
import com.prosup.proinsight.domain.model.MedicaoFuncional;
import com.prosup.proinsight.domain.model.MedicaoImc;
import com.prosup.proinsight.domain.model.MedicaoVo2Max;
import com.prosup.proinsight.domain.model.teste.Teste;
import com.prosup.proinsight.domain.model.teste.TesteImc;
import com.prosup.proinsight.domain.model.teste.TesteVo2Max;
import com.prosup.proinsight.domain.model.teste.TesteVo2MaxCooper;
import com.prosup.proinsight.domain.model.teste.TesteVo2MaxEsteiraIncremental;
import com.prosup.proinsight.domain.model.teste.aptidao_fisica_idosos.AlcancarCostas;
import com.prosup.proinsight.domain.model.teste.aptidao_fisica_idosos.FlexaoCotovelo;
import com.prosup.proinsight.domain.model.teste.aptidao_fisica_idosos.LevantarCaminhar2m5;
import com.prosup.proinsight.domain.model.teste.aptidao_fisica_idosos.MarchaEstacionaria;
import com.prosup.proinsight.domain.model.teste.aptidao_fisica_idosos.SentarAlcancarPes;
import com.prosup.proinsight.domain.model.teste.aptidao_fisica_idosos.SentarLevantar;
import com.prosup.proinsight.domain.model.teste.aptidao_fisica_idosos.TesteAptdaoFisicaIdosos;
import com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoBioimpedanciaDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoFuncionalDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoImcDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoVo2MaxDocument;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
public class AvaliacaoFisicaMapper {

    private final Map<MedicaoTipo, Function<MedicaoDocument, Medicao<?>>> documentToDomain;
    private final Map<MedicaoTipo, Function<Medicao<?>, MedicaoDocument>> domainToDocument;
    private final AquecimentoMapper aquecimentoMapper = new AquecimentoMapper();

    public AvaliacaoFisicaMapper() {
        documentToDomain = new HashMap<>();
        documentToDomain.put(MedicaoTipo.VO2_MAX, this::vo2MaxToDomain);
        documentToDomain.put(MedicaoTipo.IMC, this::imcToDomain);
        documentToDomain.put(MedicaoTipo.FUNCIONAL, this::funcionalToDomain);
        documentToDomain.put(MedicaoTipo.BIOIMPEDANCIA, this::bioimpedanciaToDomain);

        domainToDocument = new HashMap<>();
        domainToDocument.put(MedicaoTipo.VO2_MAX, this::vo2MaxToDocument);
        domainToDocument.put(MedicaoTipo.IMC, this::imcToDocument);
        domainToDocument.put(MedicaoTipo.FUNCIONAL, this::funcionalToDocument);
        domainToDocument.put(MedicaoTipo.BIOIMPEDANCIA, this::bioimpedanciaToDocument);
    }

    public AvaliacaoFisica toDomain(AvaliacaoFisicaDocument doc) {
        if (doc == null) {
            return null;
        }

        var avaliacao = new AvaliacaoFisica();
        avaliacao.setId(doc.getId());
        avaliacao.setClienteId(doc.getClienteId());
        avaliacao.setAvaliadorId(doc.getAvaliadorId());
        avaliacao.setProtocoloId(doc.getProtocoloId());
        avaliacao.setVersaoProtocolo(doc.getVersaoProtocolo());
        avaliacao.setMetadados(doc.getMetadados());

        if (doc.getMedicoes() != null && !doc.getMedicoes().isEmpty()) {
            List<Medicao<?>> medicoesDomain = doc.getMedicoes().stream()
                .map(this::convertMedicaoDocumentToDomain)
                .collect(Collectors.toList());
            avaliacao.setMedicoes(medicoesDomain);
        } else {
            avaliacao.setMedicoes(new ArrayList<>());
        }

        return avaliacao;
    }

    public AvaliacaoFisicaDocument toDocument(AvaliacaoFisica domain) {
        if (domain == null) {
            return null;
        }

        var doc = new AvaliacaoFisicaDocument();
        doc.setId(domain.getId());
        doc.setClienteId(domain.getClienteId());
        doc.setAvaliadorId(domain.getAvaliadorId());
        doc.setProtocoloId(domain.getProtocoloId());
        doc.setVersaoProtocolo(domain.getVersaoProtocolo());
        doc.setMetadados(domain.getMetadados());

        if (domain.getMedicoes() != null && !domain.getMedicoes().isEmpty()) {
            List<MedicaoDocument> medicoesDoc = domain.getMedicoes().stream()
                .map(this::convertMedicaoDomainToDocument)
                .collect(Collectors.toList());
            doc.setMedicoes(medicoesDoc);
        } else {
            doc.setMedicoes(new ArrayList<>());
        }

        return doc;
    }

    private Medicao<?> convertMedicaoDocumentToDomain(MedicaoDocument doc) {
        if (doc == null) return null;
        var fn = documentToDomain.get(doc.getTipo());
        if (fn == null) {
            throw new IllegalArgumentException("Tipo de medição não mapeado: " + doc.getTipo());
        }
        return fn.apply(doc);
    }

    private MedicaoDocument convertMedicaoDomainToDocument(Medicao<?> domain) {
        if (domain == null) return null;
        var fn = domainToDocument.get(domain.getTipo());
        if (fn == null) {
            throw new IllegalArgumentException("Tipo de medição não mapeado: " + domain.getTipo());
        }
        return fn.apply(domain);
    }

    private Medicao<?> imcToDomain(MedicaoDocument doc) {
        var i = (MedicaoImcDocument) doc;

        TesteImc teste = new TesteImc(
            i.getMassaCorporalGramas(),
            i.getAlturaCm()
        );

        MedicaoImc medicao = new MedicaoImc(
            MedicaoTipo.IMC,
            i.getMedidoEm(), i.getCreatedAt(), i.getUpdatedAt(),
            i.getObservacoes(),
            List.of(teste)
        );

        medicao.setResultado(i.getImcCalculado());
        return medicao;
    }

    private Medicao<?> bioimpedanciaToDomain(MedicaoDocument doc) {
        var b = (MedicaoBioimpedanciaDocument) doc;

        MedicaoBioimpedancia medicao = new MedicaoBioimpedancia(
            MedicaoTipo.BIOIMPEDANCIA,
            b.getMedidoEm(), b.getCreatedAt(), b.getUpdatedAt(),
            b.getObservacoes(),
            List.of()
        );
        medicao.setPesoKg(b.getPesoKg());
        medicao.setAlturaCm(b.getAlturaCm());
        medicao.setPercentualGordura(b.getPercentualGordura());
        medicao.setMassaMagraKg(b.getMassaMagraKg());
        medicao.setMassaGordaKg(b.getMassaGordaKg());
        medicao.setAguaCorporalPercentual(b.getAguaCorporalPercentual());
        medicao.setGorduraVisceral(b.getGorduraVisceral());
        medicao.setTmbKcal(b.getTmbKcal());
        medicao.setIdadeMetabolica(b.getIdadeMetabolica());
        medicao.setClassificacaoBioimpedancia(b.getClassificacaoBioimpedancia());
        return medicao;
    }

    private Medicao<?> funcionalToDomain(MedicaoDocument doc) {
        var f = (MedicaoFuncionalDocument) doc;

        var testes = new ArrayList<TesteAptdaoFisicaIdosos>();
        adicionarTesteFuncional(testes, TesteFuncionalTipo.SENTAR_LEVANTAR_30S, f.getSentarLevantar30s());
        adicionarTesteFuncional(testes, TesteFuncionalTipo.FLEXAO_COTOVELO_30S, f.getFlexaoCotovelo30s());
        adicionarTesteFuncional(testes, TesteFuncionalTipo.MARCHA_ESTACIONARIA_2MIN, f.getMarchaEstacionaria2Min());
        adicionarTesteFuncional(testes, TesteFuncionalTipo.SENTAR_ALCANCAR_PES, f.getSentarAlcancarPes());
        adicionarTesteFuncional(testes, TesteFuncionalTipo.ALCANCAR_COSTAS, f.getAlcancarCostas());
        adicionarTesteFuncional(testes, TesteFuncionalTipo.LEVANTAR_CAMINHAR_2M5, f.getLevantarCaminhar25m());

        MedicaoFuncional medicao = new MedicaoFuncional(
            MedicaoTipo.FUNCIONAL,
            f.getMedidoEm(), f.getCreatedAt(), f.getUpdatedAt(),
            f.getObservacoes(),
            testes
        );

        if (f.getClassificacoes() != null) {
            medicao.setClassificacoes(f.getClassificacoes());
        }
        if (f.getPercentis() != null) {
            medicao.setPercentis(f.getPercentis());
        }
        return medicao;
    }

    private static void adicionarTesteFuncional(List<TesteAptdaoFisicaIdosos> testes, TesteFuncionalTipo tipo, Double valor) {
        if (valor == null) return;
        switch (tipo) {
            case SENTAR_LEVANTAR_30S -> testes.add(new SentarLevantar(tipo, valor, valor.intValue()));
            case FLEXAO_COTOVELO_30S -> testes.add(new FlexaoCotovelo(tipo, valor, valor.intValue()));
            case MARCHA_ESTACIONARIA_2MIN -> testes.add(new MarchaEstacionaria(tipo, valor, valor.intValue()));
            case SENTAR_ALCANCAR_PES -> testes.add(new SentarAlcancarPes(tipo, valor, valor));
            case ALCANCAR_COSTAS -> testes.add(new AlcancarCostas(tipo, valor, valor));
            case LEVANTAR_CAMINHAR_2M5 -> testes.add(new LevantarCaminhar2m5(tipo, valor, valor));
        }
    }

    private Medicao<?> vo2MaxToDomain(MedicaoDocument doc) {
        var v = (MedicaoVo2MaxDocument) doc;

        var testes = new ArrayList<TesteVo2Max>();

        if (v.getProtocolo() == null) {
            throw new IllegalArgumentException("Medição VO2Max sem protocolo definido");
        }
        testes.add(switch (v.getProtocolo()) {
            case COOPER -> new TesteVo2MaxCooper(v.getDistanciaMetros());
            case ESTEIRA_INCREMENTAL -> new TesteVo2MaxEsteiraIncremental(
                    v.getVelocidadeKmh(), v.getInclinacaoPercent());
            default -> throw new IllegalArgumentException(
                    "Protocolo VO2Max não suportado na leitura: " + v.getProtocolo());
        });

        if (v.getTestesAdicionais() != null) {
            for (var item : v.getTestesAdicionais()) {
                if (item instanceof java.util.Map<?, ?> map) {
                    String protocolo = (String) map.get("protocolo");
                    if ("COOPER".equals(protocolo)) {
                        Integer dist = (Integer) map.get("distanciaMetros");
                        testes.add(new TesteVo2MaxCooper(dist != null ? dist : 0));
                    } else if ("ESTEIRA_INCREMENTAL".equals(protocolo)) {
                        Double vel = (Double) map.get("velocidadeKmh");
                        Double inc = (Double) map.get("inclinacaoPercent");
                        testes.add(new TesteVo2MaxEsteiraIncremental(vel, inc));
                    } else {
                        throw new IllegalArgumentException(
                                "Protocolo de teste adicional não suportado: " + protocolo);
                    }
                }
            }
        }

        MedicaoVo2Max medicao = new MedicaoVo2Max(
            MedicaoTipo.VO2_MAX,
            v.getMedidoEm(), v.getCreatedAt(), v.getUpdatedAt(),
            v.getObservacoes(),
            testes
        );

        medicao.setResultado(v.getVo2MaxCalculado());
        medicao.setMetsCalculado(v.getMetsCalculado());
        medicao.setTempoSegundos(v.getTempoSegundos());
        medicao.setFrequenciaCardiacaBpm(v.getFrequenciaCardiacaBpm());
        medicao.setPesoKg(v.getPesoKg());

        if (v.getFrequenciasCardiacas() != null && !v.getFrequenciasCardiacas().isEmpty()) {
            var fcMeasurements = v.getFrequenciasCardiacas().stream()
                .map(fc -> new MedicaoVo2Max.MedicaoFrequenciaCardiaca(
                        fc.getTempoDecorridoSegundos(), fc.getFcBpm()))
                .collect(Collectors.toList());
            medicao.setFrequenciasCardiacas(fcMeasurements);
        }

        medicao.setAquecimento(aquecimentoMapper.toDomain(v.getAquecimento()));

        return medicao;
    }

    private MedicaoDocument imcToDocument(Medicao<?> domain) {
        var m = (MedicaoImc) domain;
        var teste = m.getTeste();

        var doc = new MedicaoImcDocument();
        doc.setMassaCorporalGramas(teste.getMassaCorporalGramas());
        doc.setAlturaCm(teste.getAlturaCentimetros());
        doc.setImcCalculado(m.getResultado());
        doc.setMedidoEm(m.getMedidoEm());
        doc.setCreatedAt(m.getCreatedAt());
        doc.setUpdatedAt(m.getUpdatedAt());
        doc.setObservacoes(m.getObservacoes());
        return doc;
    }

    private MedicaoDocument bioimpedanciaToDocument(Medicao<?> domain) {
        var m = (MedicaoBioimpedancia) domain;

        var doc = new MedicaoBioimpedanciaDocument();
        doc.setPesoKg(m.getPesoKg());
        doc.setAlturaCm(m.getAlturaCm());
        doc.setPercentualGordura(m.getPercentualGordura());
        doc.setMassaMagraKg(m.getMassaMagraKg());
        doc.setMassaGordaKg(m.getMassaGordaKg());
        doc.setAguaCorporalPercentual(m.getAguaCorporalPercentual());
        doc.setGorduraVisceral(m.getGorduraVisceral());
        doc.setTmbKcal(m.getTmbKcal());
        doc.setIdadeMetabolica(m.getIdadeMetabolica());
        doc.setClassificacaoBioimpedancia(m.getClassificacaoBioimpedancia());
        doc.setMedidoEm(m.getMedidoEm());
        doc.setCreatedAt(m.getCreatedAt());
        doc.setUpdatedAt(m.getUpdatedAt());
        doc.setObservacoes(m.getObservacoes());
        return doc;
    }

    private MedicaoDocument funcionalToDocument(Medicao<?> domain) {
        var m = (MedicaoFuncional) domain;

        var doc = new MedicaoFuncionalDocument();
        doc.setMedidoEm(m.getMedidoEm());
        doc.setCreatedAt(m.getCreatedAt());
        doc.setUpdatedAt(m.getUpdatedAt());
        doc.setObservacoes(m.getObservacoes());
        doc.setClassificacoes(m.getClassificacoes());
        doc.setPercentis(m.getPercentis());

        if (m.getTestes() != null) {
            for (var teste : m.getTestes()) {
                if (teste == null || !(teste instanceof TesteAptdaoFisicaIdosos funcional)) {
                    continue;
                }
                switch (funcional.getTipo()) {
                    case SENTAR_LEVANTAR_30S -> doc.setSentarLevantar30s(funcional.getValor());
                    case FLEXAO_COTOVELO_30S -> doc.setFlexaoCotovelo30s(funcional.getValor());
                    case MARCHA_ESTACIONARIA_2MIN -> doc.setMarchaEstacionaria2Min(funcional.getValor());
                    case SENTAR_ALCANCAR_PES -> doc.setSentarAlcancarPes(funcional.getValor());
                    case ALCANCAR_COSTAS -> doc.setAlcancarCostas(funcional.getValor());
                    case LEVANTAR_CAMINHAR_2M5 -> doc.setLevantarCaminhar25m(funcional.getValor());
                }
            }
        }
        return doc;
    }

    private MedicaoDocument vo2MaxToDocument(Medicao<?> domain) {
        var v = (MedicaoVo2Max) domain;
        var testes = v.getTestes();

        var doc = new MedicaoVo2MaxDocument();
        doc.setVo2MaxCalculado(v.getResultado());
        doc.setMetsCalculado(v.getMetsCalculado());
        doc.setTempoSegundos(v.getTempoSegundos());
        doc.setFrequenciaCardiacaBpm(v.getFrequenciaCardiacaBpm());
        doc.setPesoKg(v.getPesoKg());
        doc.setMedidoEm(v.getMedidoEm());
        doc.setCreatedAt(v.getCreatedAt());
        doc.setUpdatedAt(v.getUpdatedAt());
        doc.setObservacoes(v.getObservacoes());
        doc.setAquecimento(aquecimentoMapper.toDocument(v.getAquecimento()));

        if (v.getFrequenciasCardiacas() != null && !v.getFrequenciasCardiacas().isEmpty()) {
            var fcDocs = v.getFrequenciasCardiacas().stream()
                .map(fc -> new MedicaoVo2MaxDocument.MedicaoFrequenciaCardiacaDocument(
                        fc.getTempoDecorridoSegundos(), fc.getFcBpm()))
                .collect(Collectors.toList());
            doc.setFrequenciasCardiacas(fcDocs);
        }

        if (testes == null || testes.isEmpty()) return doc;

        var primeiro = testes.get(0);
        doc.setProtocolo(primeiro.getProtocolo());

        if (primeiro instanceof TesteVo2MaxCooper cooper) {
            doc.setDistanciaMetros(cooper.getDistanciaMetros());
        } else if (primeiro instanceof TesteVo2MaxEsteiraIncremental esteira) {
            doc.setVelocidadeKmh(esteira.getVelocidadeKmh());
            doc.setInclinacaoPercent(esteira.getInclinacaoPercent());
        } else {
            throw new IllegalArgumentException(
                    "Teste VO2Max não suportado na escrita: " + primeiro.getClass().getSimpleName());
        }

        if (testes.size() > 1) {
            doc.setTestesAdicionais(new ArrayList<>());
            for (int i = 1; i < testes.size(); i++) {
                var t = testes.get(i);
                var map = new java.util.HashMap<String, Object>();
                if (t instanceof TesteVo2MaxCooper c) {
                    map.put("protocolo", Protocolo.COOPER.name());
                    map.put("distanciaMetros", c.getDistanciaMetros());
                } else if (t instanceof TesteVo2MaxEsteiraIncremental e) {
                    map.put("protocolo", Protocolo.ESTEIRA_INCREMENTAL.name());
                    map.put("velocidadeKmh", e.getVelocidadeKmh());
                    map.put("inclinacaoPercent", e.getInclinacaoPercent());
                } else {
                    throw new IllegalArgumentException(
                            "Teste VO2Max adicional não suportado na escrita: "
                                    + t.getClass().getSimpleName());
                }
                doc.getTestesAdicionais().add(map);
            }
        }

        return doc;
    }

    public AvaliacaoFisicaDocument toImcDocument(String clienteId, String avaliadorId, String protocoloId, MedicaoImc medicao, double imcCalculado, String classificacao) {
        var medicaoDoc = new MedicaoImcDocument();
        medicaoDoc.setMedidoEm(medicao.getMedidoEm());
        medicaoDoc.setImcCalculado(imcCalculado);
        medicaoDoc.setClassificacaoImc(classificacao);
        var teste = medicao.getTeste();
        medicaoDoc.setMassaCorporalGramas(teste.getMassaCorporalGramas());
        medicaoDoc.setAlturaCm(teste.getAlturaCentimetros());

        var avaliacaoDoc = new AvaliacaoFisicaDocument();
        avaliacaoDoc.setClienteId(clienteId);
        avaliacaoDoc.setAvaliadorId(avaliadorId);
        avaliacaoDoc.setProtocoloId(protocoloId);
        avaliacaoDoc.setMedicoes(List.of(medicaoDoc));

        return avaliacaoDoc;
    }

    public AvaliacaoFisicaDocument toFuncionalDocument(String clienteId, String avaliadorId, String protocoloId, MedicaoFuncional medicao) {
        var medicaoDoc = (MedicaoFuncionalDocument) funcionalToDocument(medicao);

        var avaliacaoDoc = new AvaliacaoFisicaDocument();
        avaliacaoDoc.setClienteId(clienteId);
        avaliacaoDoc.setAvaliadorId(avaliadorId);
        avaliacaoDoc.setProtocoloId(protocoloId);
        avaliacaoDoc.setMedicoes(List.of(medicaoDoc));

        return avaliacaoDoc;
    }

    public AvaliacaoFisicaDocument toVo2MaxDocument(String clienteId, String avaliadorId, String protocoloId, MedicaoVo2Max medicao, String classificacao) {
        var medicaoDoc = new MedicaoVo2MaxDocument();
        medicaoDoc.setMedidoEm(medicao.getMedidoEm());
        medicaoDoc.setObservacoes(medicao.getObservacoes());
        medicaoDoc.setVo2MaxCalculado(medicao.getResultado());
        medicaoDoc.setMetsCalculado(medicao.getMetsCalculado());
        medicaoDoc.setTempoSegundos(medicao.getTempoSegundos());
        medicaoDoc.setFrequenciaCardiacaBpm(medicao.getFrequenciaCardiacaBpm());
        medicaoDoc.setPesoKg(medicao.getPesoKg());
        medicaoDoc.setAquecimento(aquecimentoMapper.toDocument(medicao.getAquecimento()));

        if (medicao.getFrequenciasCardiacas() != null && !medicao.getFrequenciasCardiacas().isEmpty()) {
            var fcDocs = medicao.getFrequenciasCardiacas().stream()
                .map(fc -> new MedicaoVo2MaxDocument.MedicaoFrequenciaCardiacaDocument(
                        fc.getTempoDecorridoSegundos(), fc.getFcBpm()))
                .collect(Collectors.toList());
            medicaoDoc.setFrequenciasCardiacas(fcDocs);
        }

        var primeiroTeste = medicao.getTestes().get(0);
        medicaoDoc.setProtocolo(primeiroTeste.getProtocolo());
        if (primeiroTeste instanceof TesteVo2MaxCooper cooper) {
            medicaoDoc.setDistanciaMetros(cooper.getDistanciaMetros());
        } else if (primeiroTeste instanceof TesteVo2MaxEsteiraIncremental esteira) {
            medicaoDoc.setVelocidadeKmh(esteira.getVelocidadeKmh());
            medicaoDoc.setInclinacaoPercent(esteira.getInclinacaoPercent());
        } else {
            throw new IllegalArgumentException(
                    "Teste VO2Max não suportado na escrita: " + primeiroTeste.getClass().getSimpleName());
        }

        if (classificacao != null) {
            medicaoDoc.setClassificacaoVo2(classificacao);
        }

        if (medicao.getTestes().size() > 1) {
            medicaoDoc.setTestesAdicionais(new ArrayList<>());
            for (int i = 1; i < medicao.getTestes().size(); i++) {
                var t = medicao.getTestes().get(i);
                var map = new HashMap<String, Object>();
                if (t instanceof TesteVo2MaxCooper c) {
                    map.put("protocolo", Protocolo.COOPER.name());
                    map.put("distanciaMetros", c.getDistanciaMetros());
                } else if (t instanceof TesteVo2MaxEsteiraIncremental e) {
                    map.put("protocolo", Protocolo.ESTEIRA_INCREMENTAL.name());
                    map.put("velocidadeKmh", e.getVelocidadeKmh());
                    map.put("inclinacaoPercent", e.getInclinacaoPercent());
                } else {
                    throw new IllegalArgumentException(
                            "Teste VO2Max adicional não suportado na escrita: "
                                    + t.getClass().getSimpleName());
                }
                medicaoDoc.getTestesAdicionais().add(map);
            }
        }

        var avaliacaoDoc = new AvaliacaoFisicaDocument();
        avaliacaoDoc.setClienteId(clienteId);
        avaliacaoDoc.setAvaliadorId(avaliadorId);
        avaliacaoDoc.setProtocoloId(protocoloId);
        avaliacaoDoc.setMedicoes(List.of(medicaoDoc));

        return avaliacaoDoc;
    }
}

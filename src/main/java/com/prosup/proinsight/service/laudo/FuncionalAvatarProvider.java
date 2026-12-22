package com.prosup.proinsight.service.laudo;

import com.prosup.proinsight.domain.enums.TesteFuncionalTipo;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class FuncionalAvatarProvider {

    private static final String DIR = "images/funcional/";

    private final Map<TesteFuncionalTipo, String> cache = new ConcurrentHashMap<>();

    public String dataUri(TesteFuncionalTipo tipo) {
        if (tipo == null) {
            return null;
        }
        return cache.computeIfAbsent(tipo, FuncionalAvatarProvider::carregar);
    }

    private static String carregar(TesteFuncionalTipo tipo) {
        String arquivo = switch (tipo) {
            case SENTAR_LEVANTAR_30S -> "sentar_levantar.png";
            case FLEXAO_COTOVELO_30S -> "flexao_cotovelo.png";
            case MARCHA_ESTACIONARIA_2MIN -> "marcha_estacionaria.png";
            case SENTAR_ALCANCAR_PES -> "sentar_alcancar.png";
            case ALCANCAR_COSTAS -> "alcancar_costas.png";
            case LEVANTAR_CAMINHAR_2M5 -> "levantar_caminhar.png";
        };
        ClassPathResource resource = new ClassPathResource(DIR + arquivo);
        try (var stream = resource.getInputStream()) {
            byte[] bytes = stream.readAllBytes();
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes);
        } catch (IOException e) {
            throw new IllegalStateException("Não foi possível carregar o avatar funcional: " + arquivo, e);
        }
    }
}

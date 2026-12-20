package com.prosup.proinsight.service.laudo;

import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.svgsupport.BatikSVGDrawer;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.List;

@Component
public class LaudoPdfRenderer {

    private static final List<FontResource> FONT_RESOURCES = List.of(
        new FontResource("fonts/laudo/files/Inter-Regular.ttf", "Inter", 400),
        new FontResource("fonts/laudo/files/Inter-Medium.ttf", "Inter", 500),
        new FontResource("fonts/laudo/files/Inter-SemiBold.ttf", "Inter", 600),
        new FontResource("fonts/laudo/files/Inter-Bold.ttf", "Inter", 700),
        new FontResource("fonts/laudo/files/SpaceGrotesk-Medium.ttf", "Space Grotesk", 500),
        new FontResource("fonts/laudo/files/SpaceGrotesk-SemiBold.ttf", "Space Grotesk", 600),
        new FontResource("fonts/laudo/files/SpaceGrotesk-Bold.ttf", "Space Grotesk", 700),
        new FontResource("fonts/laudo/files/IBMPlexMono-Regular.ttf", "IBM Plex Mono", 400),
        new FontResource("fonts/laudo/files/IBMPlexMono-Medium.ttf", "IBM Plex Mono", 500),
        new FontResource("fonts/laudo/files/IBMPlexMono-SemiBold.ttf", "IBM Plex Mono", 600)
    );

    public byte[] render(String html) {
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.useFastMode();
            registerFonts(builder);
            builder.useSVGDrawer(new BatikSVGDrawer());
            builder.withHtmlContent(html, null);
            builder.toStream(output);
            builder.run();
            return output.toByteArray();
        } catch (Exception ex) {
            throw new IllegalStateException("Falha ao renderizar o laudo em PDF", ex);
        }
    }

    private static void registerFonts(PdfRendererBuilder builder) {
        for (FontResource font : FONT_RESOURCES) {
            builder.useFont(
                () -> openFont(font.resource()),
                font.family(),
                font.weight(),
                FontStyle.NORMAL,
                true
            );
        }
    }

    private static InputStream openFont(String resource) {
        InputStream stream = LaudoPdfRenderer.class.getClassLoader().getResourceAsStream(resource);
        if (stream == null) {
            throw new IllegalStateException("Fonte do laudo nao encontrada: " + resource);
        }
        return stream;
    }

    private record FontResource(String resource, String family, int weight) {
    }
}

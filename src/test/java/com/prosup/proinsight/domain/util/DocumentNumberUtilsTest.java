package com.prosup.proinsight.domain.util;

import com.prosup.proinsight.testutil.TestDocumentGenerator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentNumberUtilsTest {

    @Test
    @DisplayName("normalizeDigits deve remover não-dígitos ASCII e converter vazio/nulo para null")
    void normalizeDigits_handlesNullBlankSymbolsAndFormattedValues() {
        assertThat(DocumentNumberUtils.normalizeDigits(null)).isNull();
        assertThat(DocumentNumberUtils.normalizeDigits("")).isNull();
        assertThat(DocumentNumberUtils.normalizeDigits("   \t\n")).isNull();
        assertThat(DocumentNumberUtils.normalizeDigits("---...///")).isNull();
        assertThat(DocumentNumberUtils.normalizeDigits("abc")).isNull();
        assertThat(DocumentNumberUtils.normalizeDigits(" 529.982.247-25 ")).isEqualTo("52998224725");
        assertThat(DocumentNumberUtils.normalizeDigits(" 12.345.678/0001-95 ")).isEqualTo("12345678000195");
        assertThat(DocumentNumberUtils.normalizeDigits("52998224725")).isEqualTo("52998224725");
        // Dígito árabe-índico (não-ASCII) deve ser descartado
        assertThat(DocumentNumberUtils.normalizeDigits("٥٢٩٩٨٢٢٤٧٢٥")).isNull();
    }

    @Test
    @DisplayName("isValidCpf deve validar formato, rejeitar dígitos repetidos e validar Mod-11")
    void isValidCpf_validatesFormatRepeatedDigitsAndMod11() {
        String rawCpf = TestDocumentGenerator.nextValidCpf();
        assertThat(DocumentNumberUtils.isValidCpf(rawCpf)).isTrue();
        assertThat(DocumentNumberUtils.isValidCpf(TestDocumentGenerator.formatCpf(rawCpf))).isTrue();
        assertThat(DocumentNumberUtils.isValidCpf(" " + TestDocumentGenerator.formatCpf(rawCpf) + " ")).isTrue();

        assertThat(DocumentNumberUtils.isValidCpf(null)).isFalse();
        assertThat(DocumentNumberUtils.isValidCpf("")).isFalse();
        assertThat(DocumentNumberUtils.isValidCpf("   ")).isFalse();
        assertThat(DocumentNumberUtils.isValidCpf("00000000000")).isFalse();
        assertThat(DocumentNumberUtils.isValidCpf("11111111111")).isFalse();
        assertThat(DocumentNumberUtils.isValidCpf("111.111.111-11")).isFalse();
        assertThat(DocumentNumberUtils.isValidCpf("12345")).isFalse();
        assertThat(DocumentNumberUtils.isValidCpf("52998224720")).isFalse();
        assertThat(DocumentNumberUtils.isValidCpf("529982247-25")).isFalse();
    }

    @Test
    @DisplayName("isValidCnpj deve validar formato, rejeitar dígitos repetidos (incluindo 00000000000000) e validar Mod-11")
    void isValidCnpj_validatesFormatRepeatedDigitsAndMod11() {
        String rawCnpj = TestDocumentGenerator.nextValidCnpj();
        assertThat(DocumentNumberUtils.isValidCnpj(rawCnpj)).isTrue();
        assertThat(DocumentNumberUtils.isValidCnpj(TestDocumentGenerator.formatCnpj(rawCnpj))).isTrue();
        assertThat(DocumentNumberUtils.isValidCnpj("12.345.678/0001-95")).isTrue();
        assertThat(DocumentNumberUtils.isValidCnpj("12345678000195")).isTrue();

        assertThat(DocumentNumberUtils.isValidCnpj(null)).isFalse();
        assertThat(DocumentNumberUtils.isValidCnpj("")).isFalse();
        assertThat(DocumentNumberUtils.isValidCnpj("   ")).isFalse();
        assertThat(DocumentNumberUtils.isValidCnpj("00000000000000")).isFalse();
        assertThat(DocumentNumberUtils.isValidCnpj("00.000.000/0000-00")).isFalse();
        assertThat(DocumentNumberUtils.isValidCnpj("11111111111111")).isFalse();
        assertThat(DocumentNumberUtils.isValidCnpj("12.345.678/0001-90")).isFalse();
        assertThat(DocumentNumberUtils.isValidCnpj("123")).isFalse();
    }
}

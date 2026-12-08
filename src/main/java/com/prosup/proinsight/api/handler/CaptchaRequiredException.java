package com.prosup.proinsight.api.handler;

/**
 * Sinaliza que o cliente excedeu o limite de tentativas em um endpoint de
 * autenticação e deve resolver um captcha para continuar. Não implica espera.
 */
public class CaptchaRequiredException extends RuntimeException {

    public CaptchaRequiredException(String message) {
        super(message);
    }
}

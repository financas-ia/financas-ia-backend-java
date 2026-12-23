package com.example.financas.shared.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
public class MailService {

    private static final Logger log = LoggerFactory.getLogger(MailService.class);

    private final JavaMailSender mailSender;
    private final String from;
    private final String frontendUrl;

    public MailService(JavaMailSender mailSender,
                       @Value("${app.mail.from:}") String from,
                       @Value("${app.frontend-url:}") String frontendUrl) {
        this.mailSender = mailSender;
        this.from = from;
        this.frontendUrl = frontendUrl;
    }

    public void sendTwoFactorCode(String toEmail, String code) {
        SimpleMailMessage message = new SimpleMailMessage();
        applyFrom(message);
        message.setTo(toEmail);
        message.setSubject("Código de Verificação - Finanças");
        message.setText("Seu código de verificação é: " + code);
        mailSender.send(message);
    }

    public void sendEmailChangeCode(String newEmail, String code) {
        SimpleMailMessage message = new SimpleMailMessage();
        applyFrom(message);
        message.setTo(newEmail);
        message.setSubject("Confirmação de novo e-mail - Finanças");
        message.setText("Seu código para confirmar o novo e-mail é: " + code + "\n\nEle é válido por 10 minutos.");
        mailSender.send(message);
    }

    /**
     * Envia o link de redefinição. Sem FRONTEND_URL configurada não há link válido: não envia e loga ERROR
     * (o token nunca é logado).
     *
     * @return true se o e-mail foi enviado
     */
    public boolean sendResetPasswordEmail(String toEmail, String token) {
        if (frontendUrl == null || frontendUrl.isBlank()) {
            log.error("FRONTEND_URL nao configurada: e-mail de recuperacao de senha nao enviado");
            return false;
        }
        String base = frontendUrl.trim().replaceAll("/+$", "");

        SimpleMailMessage message = new SimpleMailMessage();
        applyFrom(message);
        message.setTo(toEmail);
        message.setSubject("Redefinição de Senha - Finanças");
        message.setText("Você solicitou a redefinição de senha. Acesse o link abaixo para redefinir sua senha:\n\n" +
                base + "/reset-password?token=" + token + "\n\n" +
                "Este link é válido por 10 minutos.");
        mailSender.send(message);
        return true;
    }

    /**
     * Link de confirmacao do e-mail do cadastro (#158). Mesma regra do link de senha: sem FRONTEND_URL nao envia.
     *
     * @return true se o e-mail foi enviado
     */
    public boolean sendEmailVerificationEmail(String toEmail, String token) {
        if (frontendUrl == null || frontendUrl.isBlank()) {
            log.error("FRONTEND_URL nao configurada: e-mail de verificacao nao enviado");
            return false;
        }
        String base = frontendUrl.trim().replaceAll("/+$", "");

        SimpleMailMessage message = new SimpleMailMessage();
        applyFrom(message);
        message.setTo(toEmail);
        message.setSubject("Confirme seu e-mail - Finanças");
        message.setText("Seu cadastro foi recebido. Acesse o link abaixo para confirmar seu e-mail:\n\n" +
                base + "/verify-email?token=" + token + "\n\n" +
                "Este link é válido por 24 horas. Se você não se cadastrou, ignore esta mensagem.");
        mailSender.send(message);
        return true;
    }

    private void applyFrom(SimpleMailMessage message) {
        if (from != null && !from.isBlank()) {
            message.setFrom(from);
        }
    }

}

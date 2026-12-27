package com.example.financas.shared.mail;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Service
public class MailService {

    /** Validade dos codigos enviados por e-mail: usada na expiracao e no texto da mensagem. */
    public static final Duration CODE_TTL = Duration.ofMinutes(10);
    /** Validade do link de confirmacao do cadastro. */
    public static final Duration LINK_TTL = Duration.ofHours(24);

    private static final Logger log = LoggerFactory.getLogger(MailService.class);

    private static final String CODE_VALIDITY = "Este código é válido por " + CODE_TTL.toMinutes() + " minutos.";
    private static final String IGNORE_NOTICE = "Se você não fez este pedido, ignore esta mensagem.";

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
        send(toEmail, "Código de Verificação - PredictIA", EmailTemplate.withCode(
                "Código de verificação",
                "Use o código abaixo para continuar a verificação em duas etapas.",
                code, CODE_VALIDITY, IGNORE_NOTICE));
    }

    public void sendEmailChangeCode(String newEmail, String code) {
        send(newEmail, "Confirmação de novo e-mail - PredictIA", EmailTemplate.withCode(
                "Confirme seu novo e-mail",
                "Use o código abaixo para confirmar o novo e-mail da sua conta.",
                code, CODE_VALIDITY, IGNORE_NOTICE));
    }

    /** Envia o codigo de redefinicao de senha (o codigo nunca e logado). */
    public void sendResetPasswordEmail(String toEmail, String code) {
        send(toEmail, "Redefinição de Senha - PredictIA", EmailTemplate.withCode(
                "Redefinição de senha",
                "Você solicitou a redefinição de senha. Use o código abaixo para continuar.",
                code, CODE_VALIDITY, IGNORE_NOTICE));
    }

    /**
     * Link de confirmacao do e-mail do cadastro (#158). Sem FRONTEND_URL nao ha link valido: nao envia.
     *
     * @return true se o e-mail foi enviado
     */
    public boolean sendEmailVerificationEmail(String toEmail, String token) {
        if (frontendUrl == null || frontendUrl.isBlank()) {
            log.error("FRONTEND_URL nao configurada: e-mail de verificacao nao enviado");
            return false;
        }
        String base = frontendUrl.trim().replaceAll("/+$", "");

        send(toEmail, "Confirme seu e-mail - PredictIA", EmailTemplate.withLink(
                "Confirme seu e-mail",
                "Seu cadastro foi recebido. Confirme seu e-mail para concluir.",
                "Confirmar e-mail",
                base + "/verify-email?token=" + token,
                "Este link é válido por " + LINK_TTL.toHours() + " horas.",
                "Se você não se cadastrou, ignore esta mensagem."));
        return true;
    }

    /** multipart/alternative: texto puro primeiro e HTML depois (o cliente prefere a ultima parte que entende). */
    private void send(String to, String subject, EmailTemplate.Content content) {
        MimeMessage message = mailSender.createMimeMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(message, "UTF-8");
            if (from != null && !from.isBlank()) {
                helper.setFrom(from);
            }
            helper.setTo(to);
            helper.setSubject(subject);

            MimeBodyPart text = new MimeBodyPart();
            text.setText(content.text(), "UTF-8", "plain");
            MimeBodyPart html = new MimeBodyPart();
            html.setText(content.html(), "UTF-8", "html");
            message.setContent(new MimeMultipart("alternative", text, html));
        } catch (MessagingException e) {
            throw new MailPreparationException("Falha ao montar o e-mail", e);
        }
        mailSender.send(message);
    }
}

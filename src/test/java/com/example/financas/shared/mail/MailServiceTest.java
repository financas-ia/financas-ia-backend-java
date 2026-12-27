package com.example.financas.shared.mail;

import jakarta.mail.BodyPart;
import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MailServiceTest {

    @Mock
    private JavaMailSender mailSender;
    private MailService mailService;

    @BeforeEach
    void setUp() {
        mailService = new MailService(mailSender, "noreply@x.com", "http://localhost:5173/");
    }

    private void stubMessage() {
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage((Session) null));
    }

    private record Sent(MimeMessage message, String text, String html) {
    }

    private Sent sent() throws Exception {
        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(captor.capture());
        MimeMessage message = captor.getValue();
        message.saveChanges();

        assertTrue(message.isMimeType("multipart/alternative"));
        MimeMultipart multipart = (MimeMultipart) message.getContent();
        assertEquals(2, multipart.getCount());
        BodyPart text = multipart.getBodyPart(0);
        BodyPart html = multipart.getBodyPart(1);
        assertTrue(text.isMimeType("text/plain"));
        assertTrue(html.isMimeType("text/html"));
        assertTrue(text.getContentType().contains("UTF-8"));
        assertTrue(html.getContentType().contains("UTF-8"));
        return new Sent(message, (String) text.getContent(), (String) html.getContent());
    }

    private static void assertRecipientAndSender(MimeMessage message, String to) throws Exception {
        assertArrayEquals(new InternetAddress[]{new InternetAddress(to)},
                message.getRecipients(Message.RecipientType.TO));
        assertArrayEquals(new InternetAddress[]{new InternetAddress("noreply@x.com")}, message.getFrom());
    }

    private static void assertBothContain(Sent sent, String... values) {
        for (String value : values) {
            assertTrue(sent.text().contains(value), "texto sem " + value);
            assertTrue(sent.html().contains(value), "html sem " + value);
        }
    }

    @Test
    void sendTwoFactorCode_sendsCodeAndValidityInBothParts() throws Exception {
        stubMessage();

        mailService.sendTwoFactorCode("u@x.com", "123456");

        Sent sent = sent();
        assertRecipientAndSender(sent.message(), "u@x.com");
        assertEquals("Código de Verificação - PredictIA", sent.message().getSubject());
        assertBothContain(sent, "123456", "10 minutos");
    }

    @Test
    void sendEmailChangeCode_sendsCodeAndValidityInBothParts() throws Exception {
        stubMessage();

        mailService.sendEmailChangeCode("novo@x.com", "654321");

        Sent sent = sent();
        assertRecipientAndSender(sent.message(), "novo@x.com");
        assertEquals("Confirmação de novo e-mail - PredictIA", sent.message().getSubject());
        assertBothContain(sent, "654321", "10 minutos");
    }

    @Test
    void sendResetPasswordEmail_sendsCodeAndValidityWithoutLink() throws Exception {
        stubMessage();

        mailService.sendResetPasswordEmail("u@x.com", "012345");

        Sent sent = sent();
        assertRecipientAndSender(sent.message(), "u@x.com");
        assertEquals("Redefinição de Senha - PredictIA", sent.message().getSubject());
        assertBothContain(sent, "012345", "10 minutos");
        assertFalse(sent.text().contains("http"));
        assertFalse(sent.html().contains("http"));
    }

    @Test
    void sendResetPasswordEmail_blankFrontendUrl_stillSendsCode() throws Exception {
        mailService = new MailService(mailSender, "noreply@x.com", " ");
        stubMessage();

        mailService.sendResetPasswordEmail("u@x.com", "012345");

        assertBothContain(sent(), "012345");
    }

    @Test
    void sendTwoFactorCode_valueWithMarkupAndMarker_escapesOnlyHtmlWithoutReprocessing() throws Exception {
        stubMessage();

        mailService.sendTwoFactorCode("u@x.com", "<b>{{notice}}$1</b>");

        Sent sent = sent();
        assertTrue(sent.text().contains("<b>{{notice}}$1</b>"));
        assertTrue(sent.html().contains("&lt;b&gt;{{notice}}$1&lt;/b&gt;"));
        assertFalse(sent.html().contains("<b>"));
    }

    @Test
    void sendEmailVerificationEmail_sendsLinkAndValidityInBothParts() throws Exception {
        stubMessage();

        assertTrue(mailService.sendEmailVerificationEmail("u@x.com", "abc-123"));

        Sent sent = sent();
        assertRecipientAndSender(sent.message(), "u@x.com");
        assertEquals("Confirme seu e-mail - PredictIA", sent.message().getSubject());
        assertBothContain(sent, "http://localhost:5173/verify-email?token=abc-123", "24 horas");
        assertTrue(sent.html().contains("href=\"http://localhost:5173/verify-email?token=abc-123\""));
    }

    @Test
    void sendEmailVerificationEmail_blankFrontendUrl_doesNotSend() {
        mailService = new MailService(mailSender, "noreply@x.com", " ");

        assertFalse(mailService.sendEmailVerificationEmail("u@x.com", "abc-123"));

        verifyNoInteractions(mailSender);
    }

    @Test
    void sendTwoFactorCode_senderFails_propagatesException() {
        stubMessage();
        doThrow(new MailSendException("smtp down")).when(mailSender).send(any(MimeMessage.class));

        assertThrows(MailSendException.class, () -> mailService.sendTwoFactorCode("u@x.com", "123456"));
    }
}

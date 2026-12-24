package com.example.financas.shared.mail;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class MailServiceTest {

    @Mock
    private JavaMailSender mailSender;
    private MailService mailService;

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        mailService = new MailService(mailSender, "noreply@x.com", "http://localhost:5173");
    }

    private SimpleMailMessage sent() {
        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(captor.capture());
        return captor.getValue();
    }

    @Test
    void sendTwoFactorCode_sendsMessageWithRecipientSubjectAndCode() {
        mailService.sendTwoFactorCode("u@x.com", "123456");

        SimpleMailMessage message = sent();
        assertArrayEquals(new String[]{"u@x.com"}, message.getTo());
        assertNotNull(message.getFrom());
        assertTrue(message.getSubject().contains("Verifica"));
        assertTrue(message.getText().contains("123456"));
    }

    @Test
    void sendResetPasswordEmail_sendsCodeAndValidityWithoutLink() {
        mailService.sendResetPasswordEmail("u@x.com", "012345");

        SimpleMailMessage message = sent();
        assertArrayEquals(new String[]{"u@x.com"}, message.getTo());
        assertTrue(message.getSubject().contains("Redefini"));
        assertEquals("noreply@x.com", message.getFrom());
        assertTrue(message.getText().contains("012345"));
        assertTrue(message.getText().contains("10 minutos"));
        org.junit.jupiter.api.Assertions.assertFalse(message.getText().contains("http"));
    }

    @Test
    void sendResetPasswordEmail_blankFrontendUrl_stillSendsCode() {
        mailService = new MailService(mailSender, "noreply@x.com", " ");

        mailService.sendResetPasswordEmail("u@x.com", "012345");

        assertTrue(sent().getText().contains("012345"));
    }

    @Test
    void sendTwoFactorCode_senderFails_propagatesException() {
        doThrow(new MailSendException("smtp down")).when(mailSender).send(any(SimpleMailMessage.class));

        assertThrows(MailSendException.class, () -> mailService.sendTwoFactorCode("u@x.com", "123456"));
    }

    @Test
    void sendResetPasswordEmail_senderFails_propagatesException() {
        doThrow(new MailSendException("smtp down")).when(mailSender).send(any(SimpleMailMessage.class));

        assertThrows(MailSendException.class, () -> mailService.sendResetPasswordEmail("u@x.com", "tok"));
    }
}

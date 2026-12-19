package com.example.financas.auth.service;

import com.example.financas.auth.domain.entity.TwoFactorCode;
import com.example.financas.auth.repository.TwoFactorCodeRepository;
import com.example.financas.shared.mail.MailService;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.List;

@Service
public class TwoFactorCodeService {

    static final String INVALID_CODE_MESSAGE = "Invalid two-factor code";

    private final UserRepository userRepository;
    private final MailService mailService;
    private final TwoFactorCodeRepository twoFactorCodeRepository;

    public TwoFactorCodeService(UserRepository userRepository, MailService mailService, TwoFactorCodeRepository twoFactorCodeRepository) {
        this.userRepository = userRepository;
        this.mailService = mailService;
        this.twoFactorCodeRepository = twoFactorCodeRepository;
    }

    public String genareteTwoFactorCode(){
        SecureRandom random = new SecureRandom();
        int number = random.nextInt(1000000);
        return String.format("%06d", number);
    }

    public void sendTwoFactorCode(String email, String code) {
        this.mailService.sendTwoFactorCode(email, code);
    }

    public void SaveTwoFactorCode(User user, String code) {
        List<TwoFactorCode>existingCodes = this.twoFactorCodeRepository.findByUserAndValidTrue(user);
        existingCodes.forEach(c -> c.setValid(false));
        this.twoFactorCodeRepository.saveAll(existingCodes);

        TwoFactorCode twoFactorCode = new TwoFactorCode();
        twoFactorCode.setUser(user);
        twoFactorCode.setCode(code);
        twoFactorCode.setExpirationTime(genExpirationTime());
        twoFactorCode.setValid(true);

        this.twoFactorCodeRepository.save(twoFactorCode);
    }

    // Codigo inexistente, ja usado ou expirado: mesma excecao e mesma mensagem (nao revela o motivo).
    public void validTwoFactorCode(User user, String code) {
        TwoFactorCode twoFactorCode = this.twoFactorCodeRepository.findByCodeAndUserAndValidTrue(code, user)
                .filter(c -> !c.getExpirationTime().isBefore(Instant.now()))
                .orElseThrow(() -> new BadCredentialsException(INVALID_CODE_MESSAGE));

        twoFactorCode.setValid(false);
        this.twoFactorCodeRepository.save(twoFactorCode);
    }

    public Instant genExpirationTime() {
        return Instant.now().plus(10, java.time.temporal.ChronoUnit.MINUTES);
    }
}

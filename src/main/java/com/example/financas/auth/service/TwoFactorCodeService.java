package com.example.financas.auth.service;

import com.example.financas.auth.domain.entity.TwoFactorCode;
import com.example.financas.auth.repository.TwoFactorCodeRepository;
import com.example.financas.shared.mail.MailService;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.List;

@Service
public class TwoFactorCodeService {

    static final String INVALID_CODE_MESSAGE = "Invalid two-factor code";

    private final UserRepository userRepository;
    private final MailService mailService;
    private final TwoFactorCodeRepository twoFactorCodeRepository;
    private final BCryptPasswordEncoder passwordEncoder;
    private final Clock clock;

    public TwoFactorCodeService(UserRepository userRepository, MailService mailService,
                                TwoFactorCodeRepository twoFactorCodeRepository,
                                BCryptPasswordEncoder passwordEncoder, Clock clock) {
        this.userRepository = userRepository;
        this.mailService = mailService;
        this.twoFactorCodeRepository = twoFactorCodeRepository;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    public String generateTwoFactorCode(){
        SecureRandom random = new SecureRandom();
        int number = random.nextInt(1000000);
        return String.format("%06d", number);
    }

    public void sendTwoFactorCode(String email, String code) {
        this.mailService.sendTwoFactorCode(email, code);
    }

    public void saveTwoFactorCode(User user, String code) {
        List<TwoFactorCode>existingCodes = this.twoFactorCodeRepository.findByUserAndValidTrue(user);
        existingCodes.forEach(c -> c.setValid(false));
        this.twoFactorCodeRepository.saveAll(existingCodes);

        TwoFactorCode twoFactorCode = new TwoFactorCode();
        twoFactorCode.setUser(user);
        // O banco guarda so o hash BCrypt; o codigo em claro vai apenas no e-mail.
        twoFactorCode.setCode(passwordEncoder.encode(code));
        twoFactorCode.setExpirationTime(genExpirationTime());
        twoFactorCode.setValid(true);

        this.twoFactorCodeRepository.save(twoFactorCode);
    }

    // Codigo inexistente, ja usado ou expirado: mesma excecao e mesma mensagem (nao revela o motivo).
    public void validTwoFactorCode(User user, String code) {
        Instant now = Instant.now(clock);
        TwoFactorCode twoFactorCode = this.twoFactorCodeRepository.findByUserAndValidTrue(user).stream()
                .filter(c -> !c.getExpirationTime().isBefore(now))
                .filter(c -> passwordEncoder.matches(code, c.getCode()))
                .findFirst()
                .orElseThrow(() -> new BadCredentialsException(INVALID_CODE_MESSAGE));

        // Invalidacao condicional: se outra requisicao ja consumiu o mesmo codigo, esta recebe 401.
        if (this.twoFactorCodeRepository.consume(twoFactorCode.getId(), now) != 1) {
            throw new BadCredentialsException(INVALID_CODE_MESSAGE);
        }
    }

    /** Invalida os codigos vigentes (a cada 5 erros acumulados); um novo login gera outro codigo. */
    @Transactional
    public void invalidateCodes(User user) {
        List<TwoFactorCode> codes = this.twoFactorCodeRepository.findByUserAndValidTrue(user);
        codes.forEach(c -> c.setValid(false));
        this.twoFactorCodeRepository.saveAll(codes);
    }

    public Instant genExpirationTime() {
        return Instant.now(clock).plus(10, java.time.temporal.ChronoUnit.MINUTES);
    }
}

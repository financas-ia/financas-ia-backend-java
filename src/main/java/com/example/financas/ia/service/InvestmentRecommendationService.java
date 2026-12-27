package com.example.financas.ia.service;

import com.example.financas.ia.config.InvestmentAiProperties;
import com.example.financas.ia.ratelimit.AiRateLimiter;
import com.example.financas.investment.domain.dto.ClassAllocation;
import com.example.financas.investment.domain.dto.Disclaimer;
import com.example.financas.investment.domain.dto.RecommendationDTO;
import com.example.financas.investment.domain.entity.InvestmentPosition;
import com.example.financas.investment.domain.entity.InvestmentRecommendation;
import com.example.financas.investment.domain.entity.InvestmentRecommendationItem;
import com.example.financas.investment.domain.entity.InvestorProfile;
import com.example.financas.investment.domain.entity.MarketIndicator;
import com.example.financas.investment.domain.enums.AllocationStatus;
import com.example.financas.investment.domain.enums.AssetsStatus;
import com.example.financas.investment.domain.enums.RecommendationItemKind;
import com.example.financas.investment.domain.enums.RiskProfile;
import com.example.financas.investment.repository.InvestmentPositionRepository;
import com.example.financas.investment.repository.InvestmentRecommendationItemRepository;
import com.example.financas.investment.repository.InvestmentRecommendationRepository;
import com.example.financas.investment.repository.InvestorProfileRepository;
import com.example.financas.investment.service.AllocationAdvisor;
import com.example.financas.investment.service.EconomicIndicatorService;
import com.example.financas.shared.exception.ConflictException;
import com.example.financas.shared.exception.ServiceUnavailableException;
import com.example.financas.shared.money.MoneyUtil;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Recomendacao: o Java decide (classes abaixo da faixa do perfil) e o modelo so escreve motivo e riscos. Todo numero devolvido
 * sai do banco. Nada e devolvido sem estar gravado. As chamadas externas ficam fora de transacao.
 */
@Service
public class InvestmentRecommendationService {

    static final String BUCKET = "investment-recommendation";
    static final String INDICATOR_SOURCE = "Banco Central (SGS)";
    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");
    private static final Sort ORDER = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final InvestmentAiProperties properties;
    private final AiRateLimiter rateLimiter;
    private final InvestorProfileRepository profileRepository;
    private final InvestmentPositionRepository positionRepository;
    private final InvestmentRecommendationRepository recommendationRepository;
    private final InvestmentRecommendationItemRepository itemRepository;
    private final AllocationAdvisor allocationAdvisor;
    private final EconomicIndicatorService indicatorService;
    private final RecommendationWriter writer;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public InvestmentRecommendationService(InvestmentAiProperties properties, AiRateLimiter rateLimiter,
                                           InvestorProfileRepository profileRepository,
                                           InvestmentPositionRepository positionRepository,
                                           InvestmentRecommendationRepository recommendationRepository,
                                           InvestmentRecommendationItemRepository itemRepository,
                                           AllocationAdvisor allocationAdvisor, EconomicIndicatorService indicatorService,
                                           RecommendationWriter writer, PlatformTransactionManager transactionManager,
                                           Clock clock) {
        this.properties = properties;
        this.rateLimiter = rateLimiter;
        this.profileRepository = profileRepository;
        this.positionRepository = positionRepository;
        this.recommendationRepository = recommendationRepository;
        this.itemRepository = itemRepository;
        this.allocationAdvisor = allocationAdvisor;
        this.indicatorService = indicatorService;
        this.writer = writer;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    private record Input(RiskProfile profile, List<InvestmentPosition> positions) {
    }

    public RecommendationDTO recommend(UUID userId) {
        InvestmentAiProperties.Recommendation config = properties.recommendation();
        if (!config.enabled()) {
            throw new ServiceUnavailableException("Recomendação desligada neste ambiente");
        }
        Input input = transactionTemplate.execute(status -> new Input(validProfile(userId),
                positionRepository.findByUserIdAndDeletedAtIsNullOrderByBalanceDescIdAsc(userId)));
        rateLimiter.check(userId, BUCKET, config.rateLimit().max(), config.rateLimit().window());

        List<ClassAllocation> allocations = allocationAdvisor.evaluate(input.profile(), input.positions());
        List<MarketIndicator> indicators = indicatorService.current();
        List<ClassAllocation> indicated = allocations.stream().filter(a -> a.status() == AllocationStatus.BELOW).toList();

        List<InvestmentRecommendationItem> items = new ArrayList<>();
        InvestmentRecommendation recommendation = new InvestmentRecommendation();
        recommendation.setAssetsStatus(AssetsStatus.NOT_SUPPORTED);
        Map<Integer, RecommendationWriter.Text> texts = Map.of();
        if (!indicated.isEmpty()) {
            RecommendationWriter.Result result = writer.write(context(input, allocations, indicators),
                    indicated.stream().map(a -> a.assetClass().label()).toList());
            texts = result.texts();
            if (texts.isEmpty()) {
                throw new ServiceUnavailableException("O modelo não devolveu nenhum item válido");
            }
            recommendation.setModel(result.model());
        }
        for (ClassAllocation allocation : allocations) {
            int option = indicated.indexOf(allocation);
            items.add(classItem(allocation, option < 0 ? null : texts.get(option)));
        }
        indicators.forEach(i -> items.add(indicatorItem(i)));

        recommendation.setUserId(userId);
        recommendation.setProfile(input.profile());
        recommendation.setPortfolioTotal(MoneyUtil.scale(input.positions().stream().map(InvestmentPosition::getBalance)
                .reduce(BigDecimal.ZERO, BigDecimal::add)));
        recommendation.setBalanced(indicated.isEmpty());
        recommendation.setPromptVersion(RecommendationWriter.PROMPT_VERSION);
        recommendation.setDisclaimerVersion(Disclaimer.CURRENT);
        return save(recommendation, items);
    }

    /** Mais recentes primeiro; a ordenacao pedida pelo cliente e ignorada. */
    @Transactional(readOnly = true)
    public Page<RecommendationDTO> list(UUID userId, Pageable pageable) {
        Page<InvestmentRecommendation> page = recommendationRepository.findByUserIdAndDeletedAtIsNull(userId,
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), ORDER));
        if (page.isEmpty()) {
            return page.map(r -> new RecommendationDTO(r, List.of()));
        }
        Map<UUID, List<InvestmentRecommendationItem>> items = itemRepository
                .findByRecommendationIdInAndDeletedAtIsNullOrderByPositionAsc(
                        page.map(InvestmentRecommendation::getId).getContent())
                .stream().collect(Collectors.groupingBy(InvestmentRecommendationItem::getRecommendationId));
        return page.map(r -> new RecommendationDTO(r, items.getOrDefault(r.getId(), List.of())));
    }

    private InvestorProfile activeProfile(UUID userId) {
        return profileRepository.findByUserIdAndDeletedAtIsNull(userId)
                .orElseThrow(() -> new ConflictException("Responda o questionário de perfil antes de pedir uma recomendação"));
    }

    private RiskProfile validProfile(UUID userId) {
        InvestorProfile profile = activeProfile(userId);
        if (LocalDate.now(clock.withZone(SAO_PAULO)).isAfter(profile.getValidUntil())) {
            throw new ConflictException("O perfil de investidor venceu; responda o questionário novamente");
        }
        return profile.getProfile();
    }

    private RecommendationDTO save(InvestmentRecommendation recommendation, List<InvestmentRecommendationItem> items) {
        return transactionTemplate.execute(status -> {
            InvestmentRecommendation saved = recommendationRepository.saveAndFlush(recommendation);
            for (int i = 0; i < items.size(); i++) {
                InvestmentRecommendationItem item = items.get(i);
                item.setRecommendationId(saved.getId());
                item.setUserId(saved.getUserId());
                item.setPosition(i);
            }
            itemRepository.saveAllAndFlush(items);
            return new RecommendationDTO(saved, items);
        });
    }

    private static String context(Input input, List<ClassAllocation> allocations, List<MarketIndicator> indicators) {
        StringBuilder sb = new StringBuilder("Perfil: ").append(input.profile().label()).append('\n');
        InvestmentContextBuilder.appendPortfolio(sb, input.positions());
        sb.append("Classes na carteira e faixa do perfil:\n");
        for (ClassAllocation a : allocations) {
            sb.append("- ").append(a.assetClass().label()).append(": ").append(InvestmentContextBuilder.number(a.currentPercent()))
                    .append("% (faixa de ").append(InvestmentContextBuilder.number(a.minPercent())).append("% a ")
                    .append(InvestmentContextBuilder.number(a.maxPercent())).append("%)\n");
        }
        if (!indicators.isEmpty()) {
            sb.append("Indicadores:\n");
            indicators.forEach(i -> sb.append("- ").append(i.getCode().label()).append(": ")
                    .append(i.getValue().stripTrailingZeros().toPlainString().replace('.', ',')).append("%, em ")
                    .append(InvestmentContextBuilder.date(i.getReferenceDate())).append('\n'));
        }
        return sb.toString();
    }

    private static InvestmentRecommendationItem classItem(ClassAllocation a, RecommendationWriter.Text text) {
        InvestmentRecommendationItem item = new InvestmentRecommendationItem();
        item.setKind(RecommendationItemKind.CLASS);
        item.setCode(a.assetClass().name());
        item.setLabel(a.assetClass().label());
        item.setAssetClass(a.assetClass());
        item.setAllocationStatus(a.status());
        item.setCurrentPercent(a.currentPercent());
        item.setMinPercent(a.minPercent());
        item.setMaxPercent(a.maxPercent());
        applyText(item, text);
        return item;
    }

    private static void applyText(InvestmentRecommendationItem item, RecommendationWriter.Text text) {
        item.setRecommended(text != null);
        if (text != null) {
            item.setRationale(text.rationale());
            item.setRisks(text.risks());
        }
    }

    private static InvestmentRecommendationItem indicatorItem(MarketIndicator i) {
        InvestmentRecommendationItem item = new InvestmentRecommendationItem();
        item.setKind(RecommendationItemKind.INDICATOR);
        item.setCode(i.getCode().name());
        item.setLabel(i.getCode().label());
        item.setAmount(i.getValue());
        item.setReferenceDate(i.getReferenceDate());
        item.setSource(INDICATOR_SOURCE);
        return item;
    }
}

package com.example.financas.category.service;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.PluggyCategoryMap;
import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.category.repository.PluggyCategoryMapRepository;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Le o mapa uma vez (so muda por migration, entao vale ate reiniciar). As leituras do repositorio rodam em
 * transacao propria; as policies de leitura de {@code category} (padrao) e do mapa nao dependem de usuario.
 */
@Service
public class PluggyCategoryResolverImpl implements PluggyCategoryResolver {

    private final PluggyCategoryMapRepository mapRepository;
    private final CategoryRepository categoryRepository;

    private volatile Map<String, Category> cache;
    private volatile Category others;

    public PluggyCategoryResolverImpl(PluggyCategoryMapRepository mapRepository, CategoryRepository categoryRepository) {
        this.mapRepository = mapRepository;
        this.categoryRepository = categoryRepository;
    }

    @Override
    public Category resolve(String pluggyCategory) {
        if (pluggyCategory == null || pluggyCategory.isBlank()) {
            return others();
        }
        Category found = map().get(pluggyCategory.trim().toLowerCase(Locale.ROOT));
        return found != null ? found : others();
    }

    private Map<String, Category> map() {
        Map<String, Category> current = cache;
        if (current == null) {
            Map<String, Category> loaded = new HashMap<>();
            for (PluggyCategoryMap entry : mapRepository.findAll()) {
                loaded.put(entry.getPluggyCategory(), entry.getCategory());
            }
            cache = current = Map.copyOf(loaded);
        }
        return current;
    }

    private Category others() {
        Category current = others;
        if (current == null) {
            current = categoryRepository.findById(Category.OTHERS_ID)
                    .orElseThrow(() -> new IllegalStateException("Categoria padrao 'Outros' ausente (seed da V11)"));
            others = current;
        }
        return current;
    }
}

package com.example.financas.pluggy.repository;

import com.example.financas.pluggy.domain.entity.Item;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface ItemRepository extends JpaRepository<Item, UUID> {
    // Query derivada nao ganha transacao sozinha. O passo 1 do webhook chama em SystemContext e precisa de uma:
    // o contexto de RLS so e gravado no inicio da transacao; sem ela o RLS devolve zero linhas.
    @Transactional(readOnly = true)
    Optional<Item> findByPluggyItemId(String id);


}

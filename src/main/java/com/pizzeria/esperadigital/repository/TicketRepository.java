package com.pizzeria.esperadigital.repository;

import com.pizzeria.esperadigital.entity.Ticket;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface TicketRepository extends JpaRepository<Ticket, Long> {

    Optional<Ticket> findByPedido_Id(Long pedidoId);
}

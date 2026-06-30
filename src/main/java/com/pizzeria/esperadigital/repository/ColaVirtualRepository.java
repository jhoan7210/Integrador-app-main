package com.pizzeria.esperadigital.repository;

import com.pizzeria.esperadigital.entity.ColaVirtual;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface ColaVirtualRepository extends JpaRepository<ColaVirtual, Long> {

    List<ColaVirtual> findByEstadoOrderByFechaIngresoAsc(String estado);

    long countByEstadoAndFechaIngresoLessThanEqual(String estado, LocalDateTime fecha);

    Optional<ColaVirtual> findFirstByCliente_IdOrderByFechaIngresoDesc(Long clienteId);
}

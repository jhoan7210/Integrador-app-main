package com.pizzeria.esperadigital.repository;

import com.pizzeria.esperadigital.entity.Pizza;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface PizzaRepository extends JpaRepository<Pizza, Long> {

    Optional<Pizza> findFirstByTamanoIgnoreCaseAndTipoMasaIgnoreCase(String tamano, String tipoMasa);
}

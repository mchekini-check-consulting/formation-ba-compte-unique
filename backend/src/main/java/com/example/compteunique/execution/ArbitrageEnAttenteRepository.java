package com.example.compteunique.execution;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface ArbitrageEnAttenteRepository extends JpaRepository<ArbitrageEnAttente, UUID> {

	List<ArbitrageEnAttente> findAllByOrderByDepuisDesc();

}

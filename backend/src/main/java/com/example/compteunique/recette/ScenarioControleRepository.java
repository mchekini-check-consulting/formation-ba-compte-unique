package com.example.compteunique.recette;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface ScenarioControleRepository extends JpaRepository<ScenarioControle, UUID> {
}

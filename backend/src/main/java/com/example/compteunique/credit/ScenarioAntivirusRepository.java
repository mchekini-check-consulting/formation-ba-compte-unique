package com.example.compteunique.credit;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface ScenarioAntivirusRepository extends JpaRepository<ScenarioAntivirus, UUID> {
}

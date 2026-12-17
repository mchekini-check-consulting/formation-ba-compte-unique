package com.example.compteunique.catalogue;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Horaires du batch du catalogue, selon la date métier (TECH-12), en heures de Paris.
 *
 * @param heure           CU-381 : heure de la première tentative (app.catalogue.heure, 2 h).
 * @param relanceMinutes  TECH-18 : délai entre deux tentatives après un échec (app.catalogue.relance-minutes, 15).
 * @param heureLimite     TECH-18 : plus de relance à partir de cette heure (app.catalogue.heure-limite, 11 h, avant
 *                        l'heure limite des ordres de 12 h) ; alerte finale si rien n'est chargé.
 * @param heureControle   TECH-18 : alerte si aucune tentative à cette heure (app.catalogue.heure-controle, 3 h).
 * @param rattrapageJours TECH-18 : jours ouvrés précédents rattrapés au plus (app.catalogue.rattrapage-jours, 5).
 */
@Component
record ReglagesBatch(@Value("${app.catalogue.heure:2}") int heure,
		@Value("${app.catalogue.relance-minutes:15}") int relanceMinutes,
		@Value("${app.catalogue.heure-limite:11}") int heureLimite,
		@Value("${app.catalogue.heure-controle:3}") int heureControle,
		@Value("${app.catalogue.rattrapage-jours:5}") int rattrapageJours) {
}

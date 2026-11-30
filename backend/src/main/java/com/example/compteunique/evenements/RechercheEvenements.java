package com.example.compteunique.evenements;

import java.time.LocalDate;

import org.springframework.data.domain.Limit;

/** Recherche de la page /test/evenements : type et date métier facultatifs, 200 événements au plus. */
public record RechercheEvenements(String type, LocalDate date) {

	private static final int MAXIMUM = 200;
	private static final LocalDate DEBUT = LocalDate.of(1900, 1, 1);
	private static final LocalDate FIN = LocalDate.of(9999, 12, 31);

	public RechercheEvenements {
		type = type == null ? "" : type.strip();
	}

	public boolean vide() {
		return type.isEmpty() && date == null;
	}

	public LocalDate du() {
		return date == null ? DEBUT : date;
	}

	public LocalDate au() {
		return date == null ? FIN : date;
	}

	public Limit limite() {
		return Limit.of(MAXIMUM);
	}

}

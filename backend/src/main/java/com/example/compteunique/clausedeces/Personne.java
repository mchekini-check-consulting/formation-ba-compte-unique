package com.example.compteunique.clausedeces;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.persistence.Embeddable;

/** Une personne nommée, en base. */
@Embeddable
public class Personne {

	private String nom;

	private String prenom;

	private LocalDate dateNaissance;

	private BigDecimal quotePartPct;

	protected Personne() {
	}

	Personne(Beneficiaire b) {
		this.nom = b.nom();
		this.prenom = b.prenom();
		this.dateNaissance = b.dateNaissance();
		this.quotePartPct = b.quotePartPct();
	}

	Beneficiaire beneficiaire() {
		return new Beneficiaire(nom, prenom, dateNaissance, quotePartPct);
	}

}

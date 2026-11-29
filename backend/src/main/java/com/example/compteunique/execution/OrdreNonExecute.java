package com.example.compteunique.execution;

import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import com.example.compteunique.ordres.SuiviOrdres.OrdreAExecuter;
import com.example.compteunique.ordres.TypeOrdre;

// CU-377 : ordre du jour rejeté, ou resté en cours, avec son motif.
@Entity
@Table(schema = "execution", name = "ordre_non_execute")
class OrdreNonExecute {

	/** Résultat d'un ordre non exécuté ce jour-là. */
	enum Resultat {
		REJETE, EN_COURS
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private Long executionId;

	private UUID ordreId;

	private String numeroContrat;

	@Enumerated(EnumType.STRING)
	private TypeOrdre typeOrdre;

	@Enumerated(EnumType.STRING)
	private Resultat resultat;

	private String motif;

	protected OrdreNonExecute() {
	}

	OrdreNonExecute(Long executionId, OrdreAExecuter ordre, Resultat resultat, String motif) {
		this.executionId = executionId;
		this.ordreId = ordre.id();
		this.numeroContrat = ordre.numeroContrat();
		this.typeOrdre = ordre.type();
		this.resultat = resultat;
		this.motif = motif;
	}

	UUID getOrdreId() {
		return ordreId;
	}

	String getNumeroContrat() {
		return numeroContrat;
	}

	TypeOrdre getTypeOrdre() {
		return typeOrdre;
	}

	Resultat getResultat() {
		return resultat;
	}

	String getMotif() {
		return motif;
	}

}

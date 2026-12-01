package com.example.compteunique.tarifs;

import java.time.OffsetDateTime;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-529 : une exécution de la reprise des contrats existants (numéros des contrats repris, sans donnée personnelle).
@Entity
@Table(schema = "tarifs", name = "journal_reprise")
public class JournalReprise {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private OffsetDateTime executeeLe;

	private int repris;

	private int dejaRenseignes;

	private String contrats;

	protected JournalReprise() {
	}

	JournalReprise(OffsetDateTime executeeLe, int repris, int dejaRenseignes, String contrats) {
		this.executeeLe = executeeLe;
		this.repris = repris;
		this.dejaRenseignes = dejaRenseignes;
		this.contrats = contrats;
	}

	public OffsetDateTime getExecuteeLe() {
		return executeeLe;
	}

	public int getRepris() {
		return repris;
	}

	public int getDejaRenseignes() {
		return dejaRenseignes;
	}

	public String getContrats() {
		return contrats;
	}

}

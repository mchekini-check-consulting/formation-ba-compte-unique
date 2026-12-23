package com.example.compteunique.clausedeces;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;

/** CU-343 / CU-620 : une version signée de la clause d'un contrat ; son contenu n'est jamais modifié. */
@Entity
@Table(schema = "clause_deces", name = "clause")
public class ClauseSignee {

	static final int VERSION_INITIALE = 1;

	/** Un bénéficiaire signé et, s'il a accepté, la date de son acceptation. */
	@Embeddable
	public static class Designe {

		@Embedded
		private Personne personne;

		private OffsetDateTime accepteLe;

		protected Designe() {
		}

		Designe(Beneficiaire b) {
			this.personne = new Personne(b);
		}

		Beneficiaire beneficiaire() {
			return personne.beneficiaire();
		}

		boolean aAccepte() {
			return accepteLe != null;
		}

	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private String numeroContrat;

	private UUID customerId;

	private int version;

	@Enumerated(EnumType.STRING)
	private TypeClause type;

	private String versionTexte;

	private OffsetDateTime debut;

	private OffsetDateTime fin;

	@ElementCollection(fetch = FetchType.EAGER)
	@CollectionTable(schema = "clause_deces", name = "beneficiaire", joinColumns = @JoinColumn(name = "clause_id"))
	@OrderColumn(name = "rang")
	private List<Designe> beneficiaires = new ArrayList<>();

	protected ClauseSignee() {
	}

	ClauseSignee(String numeroContrat, UUID customerId, int version, Clause clause, OffsetDateTime debut) {
		this.numeroContrat = numeroContrat;
		this.customerId = customerId;
		this.version = version;
		this.type = clause.type();
		this.versionTexte = clause.versionTexte();
		this.debut = debut;
		clause.beneficiaires().forEach(b -> beneficiaires.add(new Designe(b)));
	}

	void terminer(OffsetDateTime le) {
		this.fin = le;
	}

	/** Un seul bénéficiaire qui a accepté bloque toute la clause. */
	boolean estAcceptee() {
		return beneficiaires.stream().anyMatch(Designe::aAccepte);
	}

	/** Outil de test : acceptation du bénéficiaire de ce rang, ou son annulation (date vide). */
	void accepter(int rang, OffsetDateTime le) {
		beneficiaires.get(rang).accepteLe = le;
	}

	Clause clause() {
		return new Clause(type, versionTexte, beneficiaires.stream().map(Designe::beneficiaire).toList());
	}

	int getVersion() {
		return version;
	}

	OffsetDateTime getDebut() {
		return debut;
	}

	OffsetDateTime getFin() {
		return fin;
	}

	List<Designe> getBeneficiaires() {
		return List.copyOf(beneficiaires);
	}

}

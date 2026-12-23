package com.example.compteunique.clausedeces;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;

/** CU-343 / CU-620 : demande de modification d'une clause, de la saisie à la signature par code SMS. */
@Entity
@Table(schema = "clause_deces", name = "demande")
public class DemandeClause {

	/** Étapes de la demande. */
	public enum Statut {
		A_SIGNER, SIGNE, ABANDONNE
	}

	@Id
	private UUID id;

	private UUID customerId;

	private String numeroContrat;

	@Enumerated(EnumType.STRING)
	private TypeClause type;

	private String versionTexte;

	private int versionVue;

	@Enumerated(EnumType.STRING)
	private Statut statut;

	private OffsetDateTime creeLe;

	private String codeHache;

	private OffsetDateTime codeEnvoyeLe;

	private int codesFaux;

	private OffsetDateTime bloqueJusquAu;

	private OffsetDateTime signeLe;

	private OffsetDateTime abandonneLe;

	@ElementCollection(fetch = FetchType.EAGER)
	@CollectionTable(schema = "clause_deces", name = "beneficiaire_demande", joinColumns = @JoinColumn(name = "demande_id"))
	@OrderColumn(name = "rang")
	private List<Personne> beneficiaires = new ArrayList<>();

	protected DemandeClause() {
	}

	DemandeClause(UUID id, UUID customerId, String numeroContrat, OffsetDateTime le) {
		this.id = id;
		this.customerId = customerId;
		this.numeroContrat = numeroContrat;
		this.statut = Statut.A_SIGNER;
		this.creeLe = le;
	}

	/** Nouvelle saisie : remplace la précédente et annule le code déjà envoyé. */
	void saisir(Clause clause, int versionAffichee) {
		this.type = clause.type();
		this.versionTexte = clause.versionTexte();
		this.versionVue = versionAffichee;
		this.beneficiaires.clear();
		clause.beneficiaires().forEach(b -> beneficiaires.add(new Personne(b)));
		effacerCode();
	}

	Clause clause() {
		return new Clause(type, versionTexte, beneficiaires.stream().map(Personne::beneficiaire).toList());
	}

	boolean estSignee() {
		return statut == Statut.SIGNE;
	}

	boolean estAbandonnee() {
		return statut == Statut.ABANDONNE;
	}

	/** Jamais signée : noms et dates de naissance effacés, seule la preuve des codes reste (PO, 23/12/2026). */
	void abandonner(OffsetDateTime le) {
		this.statut = Statut.ABANDONNE;
		this.abandonneLe = le;
		this.beneficiaires.clear();
		effacerCode();
	}

	void codeEnvoye(String empreinte, OffsetDateTime le) {
		this.codeHache = empreinte;
		this.codeEnvoyeLe = le;
	}

	void codeFaux() {
		codesFaux++;
	}

	void bloquer(OffsetDateTime maintenant, Duration duree) {
		codesFaux++;
		bloqueJusquAu = maintenant.plus(duree);
	}

	void signer(OffsetDateTime le) {
		this.statut = Statut.SIGNE;
		this.signeLe = le;
		effacerCode();
	}

	private void effacerCode() {
		codeHache = null;
		codeEnvoyeLe = null;
	}

	UUID getId() {
		return id;
	}

	UUID getCustomerId() {
		return customerId;
	}

	String getNumeroContrat() {
		return numeroContrat;
	}

	int getVersionVue() {
		return versionVue;
	}

	Statut getStatut() {
		return statut;
	}

	String getCodeHache() {
		return codeHache;
	}

	OffsetDateTime getCodeEnvoyeLe() {
		return codeEnvoyeLe;
	}

	int getCodesFaux() {
		return codesFaux;
	}

	OffsetDateTime getBloqueJusquAu() {
		return bloqueJusquAu;
	}

	OffsetDateTime getSigneLe() {
		return signeLe;
	}

}

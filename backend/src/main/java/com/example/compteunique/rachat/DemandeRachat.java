package com.example.compteunique.rachat;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.example.compteunique.fiscalite.FiscaliteAssuranceVie.PrelevementsRachat;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;

/** AV-11 (CU-340) : une demande de rachat partiel, de la saisie à la signature ; aucun ordre avant la signature. */
@Entity
@Table(schema = "rachat", name = "demande_rachat")
public class DemandeRachat {

	/** Étapes de la demande. */
	public enum Statut {
		A_SIGNER, SIGNE, ABANDONNE
	}

	/** Un support vendu, puis son ordre créé à la signature. */
	@Embeddable
	public static class Ligne {

		private String codeSupport;

		private BigDecimal montant;

		private UUID ordreId;

		protected Ligne() {
		}

		Ligne(String codeSupport, BigDecimal montant) {
			this.codeSupport = codeSupport;
			this.montant = montant;
		}

		public String getCodeSupport() {
			return codeSupport;
		}

		public BigDecimal getMontant() {
			return montant;
		}

		public UUID getOrdreId() {
			return ordreId;
		}

	}

	@Id
	private UUID id;

	private UUID customerId;

	private String numeroContrat;

	private Long compteCrediteId;

	private BigDecimal montant;

	/** Gestion libre : support choisi ; vide = prorata. */
	private String supportChoisi;

	@Enumerated(EnumType.STRING)
	private OptionFiscale optionFiscale;

	private BigDecimal gainsEstimes;

	private BigDecimal abattementEstime;

	private BigDecimal abattementRestantEstime;

	private BigDecimal impotEstime;

	private BigDecimal prelevementsSociauxEstimes;

	private BigDecimal netEstime;

	private LocalDate dateExecutionPrevue;

	@Enumerated(EnumType.STRING)
	private Statut statut;

	private OffsetDateTime creeLe;

	private OffsetDateTime saisiLe;

	private String codeHache;

	private OffsetDateTime codeEnvoyeLe;

	private int codesFaux;

	private OffsetDateTime bloqueJusquAu;

	private OffsetDateTime signeLe;

	private OffsetDateTime abandonneLe;

	private OffsetDateTime traiteLe;

	@ElementCollection(fetch = FetchType.EAGER)
	@CollectionTable(schema = "rachat", name = "ligne_rachat", joinColumns = @JoinColumn(name = "rachat_id"))
	@OrderColumn(name = "rang")
	private List<Ligne> lignes = new ArrayList<>();

	protected DemandeRachat() {
	}

	DemandeRachat(UUID id, UUID customerId, String numeroContrat, Long compteCrediteId, OffsetDateTime le) {
		this.id = id;
		this.customerId = customerId;
		this.numeroContrat = numeroContrat;
		this.compteCrediteId = compteCrediteId;
		this.statut = Statut.A_SIGNER;
		this.creeLe = le;
	}

	/** Nouvelle saisie : remplace la précédente et annule le code déjà envoyé. */
	void saisir(BigDecimal nouveauMontant, String support, OptionFiscale option, Map<String, BigDecimal> repartition,
			PrelevementsRachat estimation, LocalDate executionPrevue, OffsetDateTime le) {
		this.montant = nouveauMontant;
		this.supportChoisi = support;
		this.optionFiscale = option;
		this.lignes.clear();
		repartition.forEach((code, part) -> lignes.add(new Ligne(code, part)));
		this.gainsEstimes = estimation.gains();
		this.abattementEstime = estimation.abattementUtilise();
		this.abattementRestantEstime = estimation.abattementRestant();
		this.impotEstime = estimation.impot();
		this.prelevementsSociauxEstimes = estimation.prelevementsSociaux();
		this.netEstime = estimation.net();
		this.dateExecutionPrevue = executionPrevue;
		this.saisiLe = le;
		codeExpire();
	}

	/** Estimation affichée au récapitulatif ; impôt vide avec l'option barème. */
	PrelevementsRachat estimation() {
		return new PrelevementsRachat(gainsEstimes, abattementEstime, abattementRestantEstime, impotEstime,
				prelevementsSociauxEstimes, netEstime);
	}

	boolean estSigne() {
		return statut == Statut.SIGNE;
	}

	boolean estAbandonne() {
		return statut == Statut.ABANDONNE;
	}

	void abandonner(OffsetDateTime le) {
		this.statut = Statut.ABANDONNE;
		this.abandonneLe = le;
		this.codeHache = null;
	}

	void codeEnvoye(String empreinte, OffsetDateTime le) {
		this.codeHache = empreinte;
		this.codeEnvoyeLe = le;
	}

	final void codeExpire() {
		codeHache = null;
		codeEnvoyeLe = null;
	}

	void codeFaux() {
		codesFaux++;
	}

	void bloquer(OffsetDateTime maintenant, Duration duree) {
		codesFaux++;
		bloqueJusquAu = maintenant.plus(duree);
	}

	/** Signature : ordres passés, un identifiant par ligne, dans l'ordre. */
	void signer(OffsetDateTime le, LocalDate executionPrevue, List<UUID> ordres) {
		this.statut = Statut.SIGNE;
		this.signeLe = le;
		this.dateExecutionPrevue = executionPrevue;
		for (int i = 0; i < lignes.size(); i++) {
			lignes.get(i).ordreId = ordres.get(i);
		}
		codeExpire();
	}

	/** Tous les ordres sont calculés ou rejetés. */
	void traiter(OffsetDateTime le) {
		this.traiteLe = le;
	}

	public UUID getId() {
		return id;
	}

	public UUID getCustomerId() {
		return customerId;
	}

	public String getNumeroContrat() {
		return numeroContrat;
	}

	public Long getCompteCrediteId() {
		return compteCrediteId;
	}

	public BigDecimal getMontant() {
		return montant;
	}

	public String getSupportChoisi() {
		return supportChoisi;
	}

	public OptionFiscale getOptionFiscale() {
		return optionFiscale;
	}

	public LocalDate getDateExecutionPrevue() {
		return dateExecutionPrevue;
	}

	public Statut getStatut() {
		return statut;
	}

	public OffsetDateTime getCreeLe() {
		return creeLe;
	}

	public OffsetDateTime getSaisiLe() {
		return saisiLe;
	}

	public String getCodeHache() {
		return codeHache;
	}

	public OffsetDateTime getCodeEnvoyeLe() {
		return codeEnvoyeLe;
	}

	public int getCodesFaux() {
		return codesFaux;
	}

	public OffsetDateTime getBloqueJusquAu() {
		return bloqueJusquAu;
	}

	public OffsetDateTime getSigneLe() {
		return signeLe;
	}

	public OffsetDateTime getAbandonneLe() {
		return abandonneLe;
	}

	public OffsetDateTime getTraiteLe() {
		return traiteLe;
	}

	public List<Ligne> getLignes() {
		return List.copyOf(lignes);
	}

}

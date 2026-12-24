package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.example.compteunique.datemetier.DateMetier;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;

/** CU-602 : situation détaillée d'une cliente (V78), une seule par cliente, commune à ses dossiers. */
@Entity
@Table(schema = "credit", name = "situation_declaree")
public class SituationDeclaree {

	static final int VALIDITE_MOIS = 12;

	public enum Contrat {
		CDI, CDD, FONCTIONNAIRE, INTERIM, AUTRE
	}

	enum TypeRevenu {
		PRIME, INDEPENDANT
	}

	/** Montant net par mois, avant impôt. numero : fixe, donné par le serveur ; vide pour un nouveau salaire (CU-604). */
	@Embeddable
	public record Salaire(@Column(nullable = false) Long numero,
			@Column(nullable = false, precision = 12, scale = 2) BigDecimal montant,
			@Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) Contrat contrat,
			@Column(nullable = false) LocalDate debut) {
	}

	@Embeddable
	record RevenuAnnuel(@Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) TypeRevenu type,
			@Column(nullable = false) int annee, @Column(nullable = false, precision = 12, scale = 2) BigDecimal montant) {
	}

	@Id
	@Column(name = "customer_id", nullable = false, updatable = false)
	private UUID customerId;

	@Column(nullable = false)
	private long version;

	@Column(name = "revenus_le")
	private OffsetDateTime revenusLe;

	@Column(name = "charges_le")
	private OffsetDateTime chargesLe;

	@Column(name = "epargne_le")
	private OffsetDateTime epargneLe;

	@ElementCollection
	@CollectionTable(schema = "credit", name = "salaire_declare", joinColumns = @JoinColumn(name = "customer_id"))
	@OrderColumn(name = "position", nullable = false)
	private List<Salaire> salaires = new ArrayList<>();

	@ElementCollection
	@CollectionTable(schema = "credit", name = "revenu_annuel_declare", joinColumns = @JoinColumn(name = "customer_id"))
	private Set<RevenuAnnuel> revenusAnnuels = new HashSet<>();

	@Column(name = "pensions_recues", precision = 12, scale = 2)
	private BigDecimal pensionsRecues;

	@Column(name = "loyers_recus", precision = 12, scale = 2)
	private BigDecimal loyersRecus;

	@Column(name = "loyer_actuel", precision = 12, scale = 2)
	private BigDecimal loyerActuel;

	@Column(name = "pension_versee", precision = 12, scale = 2)
	private BigDecimal pensionVersee;

	@Column(name = "aucun_credit")
	private Boolean aucunCredit;

	private Integer adultes;

	private Integer enfants;

	@Column(name = "efface_le", nullable = false)
	private LocalDate effaceLe;

	/** Aussi pour une cliente qui n'a encore rien déclaré : version 0, tout est vide. */
	protected SituationDeclaree() {
	}

	static SituationDeclaree vide() {
		return new SituationDeclaree();
	}

	void declarerRevenus(List<Salaire> nouveaux, Set<RevenuAnnuel> annuels, BigDecimal pensions, BigDecimal loyers,
			OffsetDateTime quand) {
		if (!salaires.equals(nouveaux)) {
			salaires.clear();
			salaires.addAll(nouveaux);
		}
		if (!revenusAnnuels.equals(annuels)) {
			revenusAnnuels.clear();
			revenusAnnuels.addAll(annuels);
		}
		pensionsRecues = pensions;
		loyersRecus = loyers;
		revenusLe = quand;
		prolonger(quand);
	}

	void declarerCharges(Boolean aucun, BigDecimal loyer, BigDecimal pension, OffsetDateTime quand) {
		aucunCredit = aucun;
		loyerActuel = loyer;
		pensionVersee = pension;
		chargesLe = quand;
		prolonger(quand);
	}

	void declarerFoyer(int nombreAdultes, int nombreEnfants, OffsetDateTime quand) {
		adultes = nombreAdultes;
		enfants = nombreEnfants;
		epargneLe = quand;
		prolonger(quand);
	}

	/** Le contenu a changé, pas seulement sa date. */
	void nouvelleVersion() {
		version++;
	}

	private void prolonger(OffsetDateTime quand) {
		effaceLe = jour(quand).plusMonths(VALIDITE_MOIS);
	}

	/** Moins de 12 mois : reprise telle quelle ; ensuite, à vérifier. */
	static boolean aJour(OffsetDateTime declareeLe, LocalDate aujourdhui) {
		return declareeLe != null && jour(declareeLe).plusMonths(VALIDITE_MOIS).isAfter(aujourdhui);
	}

	private static LocalDate jour(OffsetDateTime quand) {
		return quand.atZoneSameInstant(DateMetier.PARIS).toLocalDate();
	}

	public UUID getCustomerId() {
		return customerId;
	}

	public long getVersion() {
		return version;
	}

	public OffsetDateTime getRevenusLe() {
		return revenusLe;
	}

	public OffsetDateTime getChargesLe() {
		return chargesLe;
	}

	public OffsetDateTime getEpargneLe() {
		return epargneLe;
	}

	public List<Salaire> getSalaires() {
		return salaires;
	}

	Set<RevenuAnnuel> getRevenusAnnuels() {
		return revenusAnnuels;
	}

	public BigDecimal getPensionsRecues() {
		return pensionsRecues;
	}

	public BigDecimal getLoyersRecus() {
		return loyersRecus;
	}

	public BigDecimal getLoyerActuel() {
		return loyerActuel;
	}

	public BigDecimal getPensionVersee() {
		return pensionVersee;
	}

	public Boolean getAucunCredit() {
		return aucunCredit;
	}

	public Integer getAdultes() {
		return adultes;
	}

	public Integer getEnfants() {
		return enfants;
	}

	public LocalDate getEffaceLe() {
		return effaceLe;
	}

}

package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.example.compteunique.credit.SimulateurImmobilier.OrigineFrais;
import com.example.compteunique.credit.SimulateurImmobilier.Projet;
import com.example.compteunique.credit.SimulateurImmobilier.TypeBien;
import com.example.compteunique.credit.SimulateurImmobilier.UsageBien;
import com.example.compteunique.datemetier.DateMetier;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;

/** CU-600 : dossier de prêt immobilier en préparation (V77), rempli étape par étape. */
@Entity
@Table(schema = "credit", name = "dossier_immobilier")
public class DossierImmobilier {

	static final String EN_PREPARATION = "EN_PREPARATION";
	static final int CONSERVATION_MOIS = 6;

	/** Étapes du dossier, dans l'ordre de l'écran. */
	public enum Etape {
		PROJET, COUT, FINANCEMENT, REVENUS, CHARGES, EPARGNE, RECAPITULATIF;

		Etape suivante() {
			return values()[Math.min(ordinal() + 1, values().length - 1)];
		}
	}

	/** SIGNE : promesse de vente ou contrat de réservation. */
	public enum Avancement {
		JE_CHERCHE, OFFRE_ACCEPTEE, SIGNE
	}

	/** « Sur plan » n'existe que dans le dossier : ses calculs sont ceux du neuf. */
	public enum NatureBien {
		ANCIEN(TypeBien.ANCIEN), NEUF(TypeBien.NEUF), SUR_PLAN(TypeBien.NEUF), CONSTRUCTION(TypeBien.CONSTRUCTION);

		private final TypeBien typeBien;

		NatureBien(TypeBien typeBien) {
			this.typeBien = typeBien;
		}
	}

	/** INCONNU : « Je ne sais pas ». */
	public enum Dpe {
		A, B, C, D, E, F, G, INCONNU
	}

	public enum OrigineApport {
		EPARGNE, DONATION, VENTE, AUTRE
	}

	/** Étape 1. commune : commune ou adresse. */
	@Embeddable
	public record Bien(@Enumerated(EnumType.STRING) @Column(length = 20) Avancement avancement,
			@Enumerated(EnumType.STRING) @Column(name = "nature_bien", length = 20) NatureBien natureBien,
			@Enumerated(EnumType.STRING) @Column(name = "usage_bien", length = 30) UsageBien usage,
			@Column(length = 3) String departement, @Column(length = 200) String commune,
			@Column(precision = 7, scale = 2) BigDecimal surface,
			@Enumerated(EnumType.STRING) @Column(length = 10) Dpe dpe,
			@Column(name = "loyer_prevu", precision = 12, scale = 2) BigDecimal loyerPrevu,
			@Column(name = "date_limite") LocalDate dateLimite) {

		static final Bien VIDE = new Bien(null, null, null, null, null, null, null, null, null);

	}

	/** Étape 2. fraisNotaire vide dans une saisie : à estimer. */
	@Embeddable
	public record Cout(@Column(precision = 12, scale = 2) BigDecimal prix,
			@Column(precision = 12, scale = 2) BigDecimal travaux,
			@Column(name = "frais_agence", precision = 12, scale = 2) BigDecimal fraisAgence,
			@Column(name = "frais_notaire", precision = 12, scale = 2) BigDecimal fraisNotaire,
			@Column(name = "proprietaire_recent") Boolean proprietaireRecent) {

		static final Cout VIDE = new Cout(null, null, null, null, null);

		Cout avecNotaire(BigDecimal frais) {
			return new Cout(prix, travaux, fraisAgence, frais, proprietaireRecent);
		}

	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "customer_id", nullable = false, updatable = false)
	private UUID customerId;

	@Column(nullable = false, length = 20)
	private String statut;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private Etape etape;

	@Column(nullable = false)
	private long version;

	@Embedded
	private Bien bien;

	@Embedded
	private Cout cout;

	@Enumerated(EnumType.STRING)
	@Column(name = "frais_notaire_origine", length = 10)
	private OrigineFrais fraisNotaireOrigine;

	@Column(precision = 12, scale = 2)
	private BigDecimal apport;

	@ElementCollection
	@CollectionTable(schema = "credit", name = "dossier_immobilier_apport", joinColumns = @JoinColumn(name = "dossier_id"))
	@Enumerated(EnumType.STRING)
	@Column(name = "origine", nullable = false, length = 20)
	private Set<OrigineApport> origines = EnumSet.noneOf(OrigineApport.class);

	@Column(name = "duree_ans")
	private Integer dureeAns;

	/** CU-605 : début de remboursement décalé choisi, 0 sans décalage ; ignoré si le projet ne le permet plus. */
	@Column(name = "decalage_mois", nullable = false)
	private int decalageMois;

	@Column(name = "jour_prelevement")
	private Integer jourPrelevement;

	@Column(name = "simulee_le", updatable = false)
	private OffsetDateTime simuleeLe;

	@Column(name = "cree_le", nullable = false, updatable = false)
	private OffsetDateTime creeLe;

	@Column(name = "modifie_le", nullable = false)
	private OffsetDateTime modifieLe;

	@Column(name = "efface_le", nullable = false)
	private LocalDate effaceLe;

	/** CU-602 : « Ce crédit sera soldé avec ce projet », par crédit déclaré ; absent : question pas encore posée. */
	@ElementCollection
	@CollectionTable(schema = "credit", name = "credit_dossier", joinColumns = @JoinColumn(name = "dossier_id"))
	@MapKeyColumn(name = "credit_id")
	@Column(name = "solde", nullable = false)
	private Map<Long, Boolean> creditsSoldes = new HashMap<>();

	/** CU-606 : part assurée au nom de la cliente, en %, par prêt immobilier en cours. */
	@ElementCollection
	@CollectionTable(schema = "credit", name = "part_assuree", joinColumns = @JoinColumn(name = "dossier_id"))
	@MapKeyColumn(name = "credit_id")
	@Column(name = "part", nullable = false)
	private Map<Long, Integer> partsAssurees = new HashMap<>();

	/** CU-606 : première ouverture de la fiche d'information sur l'assurance. */
	@Column(name = "fiche_assurance_le")
	private OffsetDateTime ficheAssuranceLe;

	@ElementCollection
	@CollectionTable(schema = "credit", name = "epargne_dossier", joinColumns = @JoinColumn(name = "dossier_id"))
	@MapKeyColumn(name = "epargne_id")
	@Column(name = "montant", nullable = false, precision = 12, scale = 2)
	private Map<Long, BigDecimal> epargnesUtilisees = new HashMap<>();

	@ElementCollection
	@CollectionTable(schema = "credit", name = "compte_dossier", joinColumns = @JoinColumn(name = "dossier_id"))
	@MapKeyColumn(name = "compte", length = 80)
	@Column(name = "montant", nullable = false, precision = 12, scale = 2)
	private Map<String, BigDecimal> comptesUtilises = new HashMap<>();

	/** CU-604 : « Je n'ai aucun compte dans une autre banque ». */
	@Column(name = "aucun_compte_ailleurs", nullable = false)
	private boolean aucunCompteAilleurs;

	@Column(name = "confirme_le")
	private OffsetDateTime confirmeLe;

	@Column(name = "confirme_version")
	private Long confirmeVersion;

	@Column(name = "confirme_situation")
	private Long confirmeSituation;

	protected DossierImmobilier() {
	}

	DossierImmobilier(UUID customerId, OffsetDateTime creeLe) {
		this.customerId = customerId;
		this.statut = EN_PREPARATION;
		this.etape = Etape.PROJET;
		this.creeLe = creeLe;
		modifier(creeLe);
	}

	/**
	 * Départ depuis une simulation. Frais estimés : recalculés à l'étape du coût, avec les taux du jour. Simulation
	 * d'avant CU-590, sans détail : les frais restent vides, à compléter.
	 */
	DossierImmobilier(SimulationImmobiliere s, OffsetDateTime creeLe) {
		this(s.getCustomerId(), creeLe);
		this.simuleeLe = s.getSimuleeLe();
		this.bien = new Bien(null, NatureBien.valueOf(s.getTypeBien().name()), s.getUsageBien(), s.getDepartement(), null,
				null, null, null, null);
		this.fraisNotaireOrigine = s.getFraisNotaireOrigine();
		this.cout = new Cout(s.getPrix(), s.getTravaux(), s.getFraisAgence(),
				fraisNotaireOrigine == OrigineFrais.SAISIS ? s.getFraisNotaire() : null, null);
		this.apport = s.getApport();
		this.dureeAns = s.getDureeAns();
	}

	/** Toute modification : nouvelle version, et 6 mois de plus avant l'effacement. */
	private void modifier(OffsetDateTime quand) {
		this.version++;
		this.modifieLe = quand;
		prolonger(quand);
	}

	/** CU-604 : un dépôt de document repousse l'effacement sans changer la version, donc sans toucher à la confirmation. */
	void prolonger(OffsetDateTime quand) {
		this.effaceLe = quand.atZoneSameInstant(DateMetier.PARIS).toLocalDate().plusMonths(CONSERVATION_MOIS);
	}

	void declarerAucunCompteAilleurs(boolean aucun) {
		this.aucunCompteAilleurs = aucun;
	}

	void enregistrer(Etape faite, OffsetDateTime quand) {
		this.etape = faite.suivante();
		modifier(quand);
	}

	void decrire(Bien nouveau) {
		this.bien = nouveau;
	}

	/** Frais de notaire estimés ou saisis ; vides si l'estimation n'est plus possible. */
	void chiffrer(Cout nouveau, OrigineFrais origine) {
		this.cout = nouveau;
		this.fraisNotaireOrigine = origine;
	}

	void financer(BigDecimal nouvelApport, Set<OrigineApport> nouvelles, int duree) {
		this.apport = nouvelApport;
		this.origines.clear();
		this.origines.addAll(nouvelles);
		this.dureeAns = duree;
	}

	/** CU-605 : choix du plan de financement. */
	void planifier(int duree, int decalage, Integer jour, OffsetDateTime quand) {
		this.dureeAns = duree;
		this.decalageMois = decalage;
		this.jourPrelevement = jour;
		modifierLePlan(quand);
	}

	/** Nouvelle version, donc un autre onglet n'écrase rien ; une confirmation valable pour l'ancienne version la suit. */
	void modifierLePlan(OffsetDateTime quand) {
		boolean confirmee = confirmeVersion != null && confirmeVersion == version;
		modifier(quand);
		if (confirmee) {
			this.confirmeVersion = version;
		}
	}

	void repondreCredits(Map<Long, Boolean> reponses) {
		creditsSoldes.clear();
		creditsSoldes.putAll(reponses);
		partsAssurees.keySet().retainAll(reponses.keySet());
	}

	void assurer(Map<Long, Integer> parts) {
		partsAssurees.putAll(parts);
	}

	void ouvrirLaFiche(OffsetDateTime quand) {
		if (ficheAssuranceLe == null) {
			ficheAssuranceLe = quand;
		}
	}

	void utiliser(Map<Long, BigDecimal> parEpargne, Map<String, BigDecimal> parCompte) {
		epargnesUtilisees.clear();
		epargnesUtilisees.putAll(parEpargne);
		comptesUtilises.clear();
		comptesUtilises.putAll(parCompte);
	}

	/** Valable pour cette version du dossier et cette version de la situation. */
	void confirmer(long versionSituation, OffsetDateTime quand) {
		this.confirmeLe = quand;
		this.confirmeVersion = version;
		this.confirmeSituation = versionSituation;
	}

	boolean estConfirme(long versionSituation) {
		return confirmeLe != null && confirmeVersion == version && confirmeSituation == versionSituation;
	}

	/** Le même projet, tel que le simulateur le contrôle et le chiffre. */
	Projet projet(Cout c) {
		Bien b = getBien();
		return new Projet(b.natureBien() == null ? null : b.natureBien().typeBien, b.usage(), c.prix(), c.travaux(),
				c.fraisAgence(), c.fraisNotaire(), b.departement(), c.proprietaireRecent(), apport);
	}

	public Long getId() {
		return id;
	}

	public UUID getCustomerId() {
		return customerId;
	}

	public String getStatut() {
		return statut;
	}

	public Etape getEtape() {
		return etape;
	}

	public long getVersion() {
		return version;
	}

	/** Jamais null : tous les champs sont vides avant l'étape 1. */
	public Bien getBien() {
		return bien == null ? Bien.VIDE : bien;
	}

	public Cout getCout() {
		return cout == null ? Cout.VIDE : cout;
	}

	OrigineFrais getFraisNotaireOrigine() {
		return fraisNotaireOrigine;
	}

	public BigDecimal getApport() {
		return apport;
	}

	public Set<OrigineApport> getOrigines() {
		return origines;
	}

	public Integer getDureeAns() {
		return dureeAns;
	}

	public int getDecalageMois() {
		return decalageMois;
	}

	public Integer getJourPrelevement() {
		return jourPrelevement;
	}

	public Map<Long, Boolean> getCreditsSoldes() {
		return creditsSoldes;
	}

	public Map<Long, Integer> getPartsAssurees() {
		return partsAssurees;
	}

	public OffsetDateTime getFicheAssuranceLe() {
		return ficheAssuranceLe;
	}

	public Map<Long, BigDecimal> getEpargnesUtilisees() {
		return epargnesUtilisees;
	}

	public Map<String, BigDecimal> getComptesUtilises() {
		return comptesUtilises;
	}

	public boolean isAucunCompteAilleurs() {
		return aucunCompteAilleurs;
	}

	public OffsetDateTime getConfirmeLe() {
		return confirmeLe;
	}

	public OffsetDateTime getSimuleeLe() {
		return simuleeLe;
	}

	public OffsetDateTime getCreeLe() {
		return creeLe;
	}

	public OffsetDateTime getModifieLe() {
		return modifieLe;
	}

	public LocalDate getEffaceLe() {
		return effaceLe;
	}

}

package com.example.compteunique.versement;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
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

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.gestion.ModeGestion;

/**
 * AV-03 (CU-332) / PER-05 (CU-350) : fiche d'un versement libre, de la saisie du montant à la signature par code SMS.
 * « À signer » : rien n'est débité ; « signé » : compte courant débité et ordres passés, dans la même transaction (V8).
 */
@Entity
@Table(schema = "versement", name = "versement_libre")
public class VersementLibre {

	static final String A_SIGNER = "A_SIGNER";
	static final String SIGNE = "SIGNE";
	/** Code expiré ou signature bloquée sans signature valide : jamais débité, gardé pour la trace (PO 03/12/2026). */
	static final String ABANDONNE = "ABANDONNE";
	static final short COMPARTIMENT_VOLONTAIRE = 1;

	/** Une ligne de la répartition, puis l'ordre créé à la signature (V13). */
	@Embeddable
	public static class Ligne {

		private String codeSupport;

		private BigDecimal montant;

		private boolean nonCote;

		/** GL-01 (CU-525) : part en % en gestion libre ; vide en gestion pilotée ou sous mandat. */
		private BigDecimal partPct;

		private UUID ordreId;

		protected Ligne() {
		}

		Ligne(String codeSupport, BigDecimal montant, boolean nonCote, BigDecimal partPct) {
			this.codeSupport = codeSupport;
			this.montant = montant;
			this.nonCote = nonCote;
			this.partPct = partPct;
		}

		Ligne(String codeSupport, BigDecimal montant, boolean nonCote) {
			this(codeSupport, montant, nonCote, null);
		}

		public BigDecimal getPartPct() {
			return partPct;
		}

		public String getCodeSupport() {
			return codeSupport;
		}

		public BigDecimal getMontant() {
			return montant;
		}

		public boolean isNonCote() {
			return nonCote;
		}

		public UUID getOrdreId() {
			return ordreId;
		}

	}

	@Id
	private UUID id;

	private UUID customerId;

	private String numeroContrat;

	@Enumerated(EnumType.STRING)
	private Produit produit;

	@Enumerated(EnumType.STRING)
	private ModeGestion modeGestion;

	private BigDecimal montant;

	private Long compteSourceId;

	private BigDecimal partNonCotee;

	/** GL-01 (CU-525) : FONDS_EUROS, ACTUELLE ou NOUVELLE en gestion libre ; vide sinon. */
	private String choixRepartition;

	private String statut;

	private OffsetDateTime creeLe;

	private OffsetDateTime saisiLe;

	private String codeHache;

	private OffsetDateTime codeEnvoyeLe;

	private int codesFaux;

	private OffsetDateTime bloqueJusquAu;

	private OffsetDateTime signeLe;

	private OffsetDateTime abandonneLe;

	private LocalDate dateEncaissement;

	private LocalDate dateInvestissementPrevue;

	/** Assurance vie : âge de la titulaire à la date d'encaissement (V11). */
	private Short ageTitulaire;

	/** Assurance vie : versement à partir du jour des 70 ans inclus (V11, AV-15). */
	@Column(name = "apres_70_ans")
	private Boolean apres70Ans;

	/** PER : compartiment 1, versements volontaires (V12). */
	private Short compartiment;

	@ElementCollection(fetch = FetchType.EAGER)
	@CollectionTable(schema = "versement", name = "ligne_versement", joinColumns = @JoinColumn(name = "versement_id"))
	@OrderColumn(name = "rang")
	private List<Ligne> lignes = new ArrayList<>();

	protected VersementLibre() {
	}

	VersementLibre(UUID id, UUID customerId, String numeroContrat, Produit produit, Long compteSourceId,
			OffsetDateTime saisiLe) {
		this.id = id;
		this.customerId = customerId;
		this.numeroContrat = numeroContrat;
		this.produit = produit;
		this.compteSourceId = compteSourceId;
		this.statut = A_SIGNER;
		this.creeLe = saisiLe;
		this.saisiLe = saisiLe;
		this.partNonCotee = BigDecimal.ZERO;
	}

	/** Nouvelle saisie (montant, répartition) : remplace la précédente et annule le code déjà envoyé. */
	void saisir(BigDecimal montant, ModeGestion mode, String choix, List<Ligne> repartition,
			LocalDate investissementPrevu, OffsetDateTime le) {
		this.montant = montant;
		this.modeGestion = mode;
		this.choixRepartition = choix;
		this.lignes.clear();
		this.lignes.addAll(repartition);
		this.partNonCotee = repartition.stream().filter(Ligne::isNonCote).map(Ligne::getMontant)
				.reduce(BigDecimal.ZERO, BigDecimal::add);
		this.dateInvestissementPrevue = investissementPrevu;
		this.saisiLe = le;
		codeExpire();
	}

	boolean estSigne() {
		return SIGNE.equals(statut);
	}

	boolean estAbandonne() {
		return ABANDONNE.equals(statut);
	}

	/**
	 * Code expiré ou signature bloquée sans signature valide (PO 03/12/2026) : le versement est abandonné, le code
	 * effacé ; l'heure d'envoi et le blocage restent pour la trace (le blocage vaut toujours pour le contrat).
	 */
	void abandonner(OffsetDateTime le) {
		this.statut = ABANDONNE;
		this.abandonneLe = le;
		this.codeHache = null;
	}

	/** Vrai pendant le blocage de 30 minutes qui suit le 3e code erroné. */
	boolean estBloque(OffsetDateTime maintenant) {
		return bloqueJusquAu != null && maintenant.isBefore(bloqueJusquAu);
	}

	/** Nouveau code envoyé ; un blocage terminé remet le compteur de codes erronés à zéro. */
	void codeEnvoye(String empreinte, OffsetDateTime le) {
		if (bloqueJusquAu != null && !estBloque(le)) {
			bloqueJusquAu = null;
			codesFaux = 0;
		}
		this.codeHache = empreinte;
		this.codeEnvoyeLe = le;
	}

	void codeExpire() {
		codeHache = null;
		codeEnvoyeLe = null;
	}

	void codeFaux() {
		codesFaux++;
	}

	void bloquer(OffsetDateTime maintenant, Duration duree) {
		codesFaux++;
		codeExpire();
		bloqueJusquAu = maintenant.plus(duree);
	}

	/** Signature : débit fait, ordres passés (un identifiant par ligne, dans l'ordre de la répartition). */
	void signer(OffsetDateTime le, LocalDate encaissement, LocalDate investissementPrevu, List<UUID> ordres,
			Short age, Boolean apres70) {
		this.statut = SIGNE;
		this.signeLe = le;
		this.dateEncaissement = encaissement;
		this.dateInvestissementPrevue = investissementPrevu;
		for (int i = 0; i < lignes.size(); i++) {
			lignes.get(i).ordreId = ordres.get(i);
		}
		this.ageTitulaire = age;
		this.apres70Ans = apres70;
		this.compartiment = produit == Produit.PER ? COMPARTIMENT_VOLONTAIRE : null;
		codeExpire();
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

	public Produit getProduit() {
		return produit;
	}

	public ModeGestion getModeGestion() {
		return modeGestion;
	}

	public BigDecimal getMontant() {
		return montant;
	}

	public Long getCompteSourceId() {
		return compteSourceId;
	}

	public String getChoixRepartition() {
		return choixRepartition;
	}

	public BigDecimal getPartNonCotee() {
		return partNonCotee;
	}

	public String getStatut() {
		return statut;
	}

	public OffsetDateTime getCreeLe() {
		return creeLe;
	}

	public OffsetDateTime getSaisiLe() {
		return saisiLe;
	}

	public OffsetDateTime getAbandonneLe() {
		return abandonneLe;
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

	public LocalDate getDateEncaissement() {
		return dateEncaissement;
	}

	public LocalDate getDateInvestissementPrevue() {
		return dateInvestissementPrevue;
	}

	public Short getAgeTitulaire() {
		return ageTitulaire;
	}

	public Boolean getApres70Ans() {
		return apres70Ans;
	}

	public Short getCompartiment() {
		return compartiment;
	}

	public List<Ligne> getLignes() {
		return List.copyOf(lignes);
	}

}

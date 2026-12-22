package com.example.compteunique.rachat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import com.example.compteunique.arrondi.Arrondi;
import com.example.compteunique.fiscalite.FiscaliteAssuranceVie.PrelevementsRachat;
import com.example.compteunique.registre.Registre.SituationContrat;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

/**
 * AV-11 (CU-340) : le virement d'un rachat pour une nuit d'exécution, avec sa fiscalité calculée une seule fois sur le
 * total des supports vendus cette nuit-là, puis jamais recalculée.
 */
@Entity
@Table(schema = "rachat", name = "paiement")
public class Paiement {

	/** BLOQUE : gel des avoirs, jamais débloqué tout seul ; ECHEC : compte courant inactif, à verser à la main. */
	public enum Statut {
		A_VERSER, VERSE, A_REPRENDRE, BLOQUE, ECHEC
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private UUID rachatId;

	private LocalDate jourExecution;

	private BigDecimal valeurAvant;

	private BigDecimal primesAvant;

	private BigDecimal montant;

	private BigDecimal gains;

	private BigDecimal abattement;

	@Enumerated(EnumType.STRING)
	private OptionFiscale optionFiscale;

	/** Vide avec l'option barème. */
	private BigDecimal impot;

	private BigDecimal prelevementsSociaux;

	private BigDecimal net;

	@Enumerated(EnumType.STRING)
	private Statut statut;

	private OffsetDateTime calculeLe;

	private OffsetDateTime verseLe;

	/** Ordres payés : la base refuse le même ordre dans un second paiement. */
	@ElementCollection(fetch = FetchType.EAGER)
	@CollectionTable(schema = "rachat", name = "paiement_ordre", joinColumns = @JoinColumn(name = "paiement_id"))
	@Column(name = "ordre_id")
	private Set<UUID> ordres = new HashSet<>();

	protected Paiement() {
	}

	Paiement(UUID rachatId, LocalDate jourExecution, Set<UUID> ordres, BigDecimal montant, SituationContrat avant,
			PrelevementsRachat fiscalite, OptionFiscale option, OffsetDateTime calculeLe) {
		this.rachatId = rachatId;
		this.jourExecution = jourExecution;
		this.ordres = new HashSet<>(ordres);
		this.montant = montant;
		this.valeurAvant = Arrondi.euros(avant.valeur());
		this.primesAvant = Arrondi.euros(avant.primesNettes());
		this.gains = fiscalite.gains();
		this.abattement = fiscalite.abattementUtilise();
		this.optionFiscale = option;
		this.impot = fiscalite.impot();
		this.prelevementsSociaux = fiscalite.prelevementsSociaux();
		this.net = fiscalite.net();
		this.statut = Statut.A_VERSER;
		this.calculeLe = calculeLe;
	}

	void verser(OffsetDateTime le) {
		statut = Statut.VERSE;
		verseLe = le;
	}

	void suspendre(Statut raison) {
		statut = raison;
	}

	public Long getId() {
		return id;
	}

	public UUID getRachatId() {
		return rachatId;
	}

	public LocalDate getJourExecution() {
		return jourExecution;
	}

	public BigDecimal getValeurAvant() {
		return valeurAvant;
	}

	public BigDecimal getPrimesAvant() {
		return primesAvant;
	}

	public BigDecimal getMontant() {
		return montant;
	}

	public BigDecimal getGains() {
		return gains;
	}

	public BigDecimal getAbattement() {
		return abattement;
	}

	public OptionFiscale getOptionFiscale() {
		return optionFiscale;
	}

	public BigDecimal getImpot() {
		return impot;
	}

	public BigDecimal getPrelevementsSociaux() {
		return prelevementsSociaux;
	}

	public BigDecimal getNet() {
		return net;
	}

	public Statut getStatut() {
		return statut;
	}

	public OffsetDateTime getCalculeLe() {
		return calculeLe;
	}

	public OffsetDateTime getVerseLe() {
		return verseLe;
	}

	public Set<UUID> getOrdres() {
		return Set.copyOf(ordres);
	}

}

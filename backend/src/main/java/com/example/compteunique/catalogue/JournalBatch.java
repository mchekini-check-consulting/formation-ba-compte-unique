package com.example.compteunique.catalogue;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

// CU-381 : journal d'une exécution du batch (compteurs, lignes rejetées avec leur motif, statut).
// TECH-18 : chaque tentative garde sa ligne (relances comprises), avec son motif. RATTRAPAGE : jour manqué chargé plus
// tard. CONTROLE : résultat d'un contrôle (rien chargé à l'heure limite, aucune tentative à l'heure de contrôle), écrit
// une seule fois par jour pour ne jamais alerter deux fois.
@Entity
@Table(schema = "catalogue", name = "journal_batch")
class JournalBatch {

	enum Declenchement {
		AUTOMATIQUE, MANUEL, RATTRAPAGE, CONTROLE
	}

	enum Statut {
		TERMINE, ECHEC, NON_CHARGE, NON_LANCE
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private LocalDate dateMetier;

	@Enumerated(EnumType.STRING)
	private Declenchement declenchement;

	private String nomFichier;

	private OffsetDateTime debut;

	private OffsetDateTime fin;

	private int ajoutes;

	private int modifies;

	private int retires;

	private int rejetees;

	@Enumerated(EnumType.STRING)
	private Statut statut;

	private String message;

	private String motif;

	@OneToMany(cascade = CascadeType.ALL, fetch = FetchType.EAGER)
	@JoinColumn(name = "journal_id", nullable = false)
	@OrderBy("numeroLigne")
	private List<LigneRejetee> lignesRejetees = new ArrayList<>();

	protected JournalBatch() {
	}

	JournalBatch(LocalDate dateMetier, Declenchement declenchement, String nomFichier, OffsetDateTime debut) {
		this.dateMetier = dateMetier;
		this.declenchement = declenchement;
		this.nomFichier = nomFichier;
		this.debut = debut;
	}

	/** Ligne d'un contrôle (TECH-18) : statut NON_CHARGE ou NON_LANCE, avec son motif et son message. */
	static JournalBatch controle(LocalDate dateMetier, Statut statut, String motif, String message,
			OffsetDateTime le) {
		JournalBatch journal = new JournalBatch(dateMetier, Declenchement.CONTROLE,
				"catalogue_uc_" + dateMetier + ".csv", le);
		journal.statut = statut;
		journal.motif = motif;
		journal.message = message;
		journal.fin = le;
		return journal;
	}

	void terminer(int ajoutes, int modifies, int retires, List<LigneRejetee> rejets, OffsetDateTime fin) {
		this.ajoutes = ajoutes;
		this.modifies = modifies;
		this.retires = retires;
		this.rejetees = rejets.size();
		this.lignesRejetees.addAll(rejets);
		this.statut = Statut.TERMINE;
		this.fin = fin;
	}

	void echouer(String motif, String message, OffsetDateTime fin) {
		this.statut = Statut.ECHEC;
		this.motif = motif;
		this.message = message;
		this.fin = fin;
	}

	Long getId() {
		return id;
	}

	LocalDate getDateMetier() {
		return dateMetier;
	}

	Declenchement getDeclenchement() {
		return declenchement;
	}

	String getNomFichier() {
		return nomFichier;
	}

	OffsetDateTime getDebut() {
		return debut;
	}

	OffsetDateTime getFin() {
		return fin;
	}

	int getAjoutes() {
		return ajoutes;
	}

	int getModifies() {
		return modifies;
	}

	int getRetires() {
		return retires;
	}

	int getRejetees() {
		return rejetees;
	}

	Statut getStatut() {
		return statut;
	}

	String getMessage() {
		return message;
	}

	String getMotif() {
		return motif;
	}

	void motif(String motif) {
		this.motif = motif;
	}

	List<LigneRejetee> getLignesRejetees() {
		return lignesRejetees;
	}

}

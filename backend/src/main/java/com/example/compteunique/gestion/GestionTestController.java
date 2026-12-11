package com.example.compteunique.gestion;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.catalogue.Adequation.SupportInadapte;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.CatalogueService.SupportUc;
import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.gestion.Allocation.AllocationImpossible;
import com.example.compteunique.gestion.FraisDuMandat.HorsMandat;
import com.example.compteunique.gestion.FraisMandat.Nature;
import com.example.compteunique.gestion.ModeDeGestion.ContratIntrouvable;
import com.example.compteunique.gestion.ModeDeGestion.ContratVue;
import com.example.compteunique.gestion.ModeDeGestion.DemandeInvalide;
import com.example.compteunique.gestion.ModeDeGestion.ProfilRequis;
import com.example.compteunique.gestion.ModeDeGestion.Versement;
import com.example.compteunique.gestion.ModeDeGestion.VersementImpossible;
import com.example.compteunique.recette.JournalRecette;
import com.example.compteunique.tarifs.TauxDuContrat.TauxNonEnregistres;

// CU-314 / CU-338 : routes de test /test/gestion (sans session, comme les autres /test/...), sans écran (décision BA
// du 26/11/2026) : à appeler depuis Swagger en dev et qualif.
// GET  /test/gestion                    : {grille, quotas, mandats, contrats, frais}
// PUT  /test/gestion/grille/{id}        : {partMinFaibleRisquePct, partMinNonCotePct, partFondsEurosPct} (grille PER par horizon)
// PUT  /test/gestion/quotas/{profil}    : {partMinNonCotePct, partFondsEurosPct} (quota de non coté AV)
// PUT  /test/gestion/mandats/{produit}  : {tauxToutComprisPct, montantMinimum}
// POST /test/gestion/frais              : {numeroContrat} -> calcul des frais du mandat, sans prélèvement (201 ; 404, 409)
// GET  /test/gestion/signalements       : les 50 derniers signalements au back-office (non coté hors profil, AV-07)
// Absente en preprod et prod (ORDRES_SIMULES=false, helm.yaml : 404), comme les contrats de test.
@RestController
@RequestMapping("/test/gestion")
@ConditionalOnProperty(name = "app.test.ordres-simules", havingValue = "true")
public class GestionTestController {

	private final ParametresGestion parametres;
	private final FraisDuMandat frais;
	private final ModeDeGestion gestion;
	private final CompteService comptes;
	private final CatalogueService catalogue;
	private final JournalRecette journal;
	private final RepriseTauxContrats reprise;

	public GestionTestController(ParametresGestion parametres, FraisDuMandat frais, ModeDeGestion gestion,
			CompteService comptes, CatalogueService catalogue, JournalRecette journal, RepriseTauxContrats reprise) {
		this.comptes = comptes;
		this.catalogue = catalogue;
		this.journal = journal;
		this.reprise = reprise;
		this.parametres = parametres;
		this.frais = frais;
		this.gestion = gestion;
	}

	public record LigneGrille(Long id, ProfilGestion profil, int anneesMin, BigDecimal partMinFaibleRisquePct,
			BigDecimal partMinNonCotePct, BigDecimal partFondsEurosPct, boolean aValider, OffsetDateTime modifieLe,
			BigDecimal defautFaibleRisquePct, BigDecimal defautNonCotePct, BigDecimal defautFondsEurosPct) {
	}

	public record Quota(ProfilGestion profil, BigDecimal partMinNonCotePct, BigDecimal partFondsEurosPct,
			OffsetDateTime modifieLe, BigDecimal defautNonCotePct, BigDecimal defautFondsEurosPct) {
	}

	public record Mandat(Produit produit, BigDecimal tauxToutComprisPct, BigDecimal montantMinimum,
			OffsetDateTime modifieLe) {
	}

	public record Contrat(String numeroContrat, Produit produit, ModeGestion mode, ProfilGestion profil,
			OffsetDateTime changeLe) {
	}

	public record Frais(String numeroContrat, int annee, Nature nature, OffsetDateTime calculeLe, BigDecimal encours,
			BigDecimal tauxToutComprisPct, BigDecimal fraisCliente, BigDecimal coutReelSupports,
			BigDecimal ecartEtablissement) {
	}

	public record Parametres(List<LigneGrille> grille, List<Quota> quotas, List<Mandat> mandats,
			List<Contrat> contrats, List<Frais> frais, GestionLibre gestionLibre) {
	}

	/** GL-01 (CU-525) : minimum par support d'une répartition en gestion libre. */
	public record GestionLibre(BigDecimal minimumParSupport, BigDecimal defautMinimumParSupport,
			OffsetDateTime modifieLe) {
	}

	public record ModificationGestionLibre(BigDecimal minimumParSupport) {
	}

	/** Part du fonds en euros vide : inchangée. */
	public record ModificationGrille(BigDecimal partMinFaibleRisquePct, BigDecimal partMinNonCotePct,
			BigDecimal partFondsEurosPct) {
	}

	public record ModificationQuota(BigDecimal partMinNonCotePct, BigDecimal partFondsEurosPct) {
	}

	public record ModificationMandat(BigDecimal tauxToutComprisPct, BigDecimal montantMinimum) {
	}

	public record Signalement(String numeroContrat, String codeIsin, String support, BigDecimal montant, int niveauRisque,
			ProfilGestion profil, OffsetDateTime signaleLe, String statut) {
	}

	public record DemandeFrais(String numeroContrat) {
	}

	/** Contrat de test à créer pour la cliente dont l'identifiant est saisi. */
	public record DemandeContrat(String identifiant, Produit produit) {
	}

	public record DemandeVersement(String numeroContrat, UUID id, BigDecimal montant) {
	}

	public record FraisDuMandatVue(List<Contrat> contratsSousMandat, List<Frais> frais) {
	}

	public record Refus(String message) {
	}

	@GetMapping
	public Parametres parametres() {
		return new Parametres(parametres.grille().stream().map(GestionTestController::ligne).toList(),
				parametres.quotas().stream().map(GestionTestController::quota).toList(),
				parametres.mandats().stream().map(this::mandat).toList(),
				parametres.contrats().stream().map(GestionTestController::contrat).toList(),
				frais.derniers().stream().map(GestionTestController::frais).toList(), gestionLibre(parametres.gestionLibre()));
	}

	@PutMapping("/grille/{id}")
	public LigneGrille modifierGrille(@PathVariable("id") long id, @RequestBody ModificationGrille modification) {
		return ligne(parametres.modifierGrille(id, modification.partMinFaibleRisquePct(),
				modification.partMinNonCotePct(), modification.partFondsEurosPct()));
	}

	@PutMapping("/quotas/{profil}")
	public Quota modifierQuota(@PathVariable("profil") ProfilGestion profil,
			@RequestBody ModificationQuota modification) {
		return quota(parametres.modifierQuota(profil, modification.partMinNonCotePct(), modification.partFondsEurosPct()));
	}

	@PutMapping("/gestion-libre")
	public GestionLibre modifierGestionLibre(@RequestBody ModificationGestionLibre modification) {
		return gestionLibre(parametres.modifierMinimumParSupport(modification.minimumParSupport()));
	}

	@PutMapping("/mandats/{produit}")
	public Mandat modifierMandat(@PathVariable("produit") Produit produit,
			@RequestBody ModificationMandat modification) {
		return mandat(parametres.modifierMandat(produit, modification.tauxToutComprisPct(),
				modification.montantMinimum()));
	}

	/** CU-467 : « Revenir aux valeurs par défaut » (grille PER et quotas de non coté). */
	@PostMapping("/valeurs-par-defaut")
	public Parametres valeursParDefaut() {
		parametres.revenirAuxValeursParDefaut();
		return parametres();
	}

	/** Contrat de test, sans session (la cliente est désignée par son identifiant). */
	@PostMapping("/contrats")
	@ResponseStatus(HttpStatus.CREATED)
	public Contrat creerContrat(@RequestBody DemandeContrat demande) {
		if (demande.produit() == null) {
			throw new DemandeInvalide("Choisissez un produit.");
		}
		ContratVue contrat = gestion.creerContratDeTest(
				comptes.compteParIdentifiant(demande.identifiant()).getCustomerId(), demande.produit()).contrat();
		journal.enregistrer("/test/contrats", "Contrat de test " + demande.produit(), null, contrat.numeroContrat());
		return new Contrat(contrat.numeroContrat(), demande.produit(), contrat.mode(), contrat.profil(),
				contrat.changeLe());
	}

	/** CU-529 : rejoue la reprise des taux de frais des contrats existants (sans doublon). */
	@PostMapping("/reprise-taux")
	public RepriseTauxContrats.Resultat reprendreLesTaux() {
		RepriseTauxContrats.Resultat resultat = reprise.executer();
		journal.enregistrer("/test/contrats", "Reprise des taux de frais", null, "contrats repris : "
				+ resultat.repris().size() + ", déjà renseignés : " + resultat.dejaRenseignes());
		return resultat;
	}

	/** Versement réparti sur un contrat de test en gestion pilotée (CU-338 : 80 € et 98,77 €). */
	@PostMapping("/versements")
	@ResponseStatus(HttpStatus.CREATED)
	public Versement verser(@RequestBody DemandeVersement demande) {
		Versement versement = gestion.verserEnTest(demande.numeroContrat(), demande.id(), demande.montant());
		journal.enregistrer("/test/ordres", "Versement réparti, " + demande.numeroContrat().strip(), null,
				demande.montant() + " €");
		return versement;
	}

	/** Frais du mandat : contrats sous mandat et 50 derniers calculs. */
	@GetMapping("/frais")
	public FraisDuMandatVue fraisDuMandat() {
		return new FraisDuMandatVue(frais.contratsSousMandat().stream().map(GestionTestController::contrat).toList(),
				frais.derniers().stream().map(GestionTestController::frais).toList());
	}

	/** « Calculer les frais de l'année » : calcul marqué « test », remplacé à chaque clic. */
	@PostMapping("/frais/annee")
	public FraisDuMandatVue calculerAnnee() {
		frais.calculerTest();
		return fraisDuMandat();
	}

	/** Calculs de frais d'un contrat de test (vidage, PO 30/11/2026). */
	@DeleteMapping("/frais")
	public FraisDuMandatVue supprimerFrais(@RequestParam("contrat") String contrat) {
		frais.supprimerTest(contrat);
		return fraisDuMandat();
	}

	@PostMapping("/frais")
	@ResponseStatus(HttpStatus.CREATED)
	public Frais calculer(@RequestBody DemandeFrais demande) {
		return frais(frais.calculer(demande.numeroContrat()));
	}

	@GetMapping("/signalements")
	public List<Signalement> signalements() {
		return gestion.signalements().stream().map(s -> new Signalement(s.getNumeroContrat(), s.getCodeIsin(),
				catalogue.support(s.getCodeIsin()).map(SupportUc::nom).orElse(null), s.getMontant(), s.getNiveauRisque(), s.getProfil(), paris(s.getSignaleLe()), s.getStatut())).toList();
	}

	@ExceptionHandler(DemandeInvalide.class)
	public ResponseEntity<Refus> invalide(DemandeInvalide refus) {
		return ResponseEntity.badRequest().body(new Refus(refus.getMessage()));
	}

	@ExceptionHandler(ContratIntrouvable.class)
	public ResponseEntity<Refus> introuvable(ContratIntrouvable refus) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus(refus.getMessage()));
	}

	@ExceptionHandler(HorsMandat.class)
	public ResponseEntity<Refus> horsMandat(HorsMandat refus) {
		return ResponseEntity.status(HttpStatus.CONFLICT).body(new Refus(refus.getMessage()));
	}

	private static LigneGrille ligne(GrilleHorizonPer l) {
		return new LigneGrille(l.getId(), l.getProfil(), l.getAnneesMin(), l.getPartMinFaibleRisquePct(),
				l.getPartMinNonCotePct(), l.getPartFondsEurosPct(), l.isAValider(), paris(l.getModifieLe()), l.getDefautFaibleRisquePct(),
				l.getDefautNonCotePct(), l.getDefautFondsEurosPct());
	}

	private Mandat mandat(ParametreMandat m) {
		return new Mandat(m.getProduit(), parametres.tauxMandat(m.getProduit()), m.getMontantMinimum(),
				paris(m.getModifieLe()));
	}

	private static Frais frais(FraisMandat f) {
		return new Frais(f.getNumeroContrat(), f.getAnnee(), f.getNature(), paris(f.getCalculeLe()), f.getEncours(), f.getTauxToutComprisPct(),
				f.getFraisCliente(), f.getCoutReelSupports(), f.getEcartEtablissement());
	}

	private static OffsetDateTime paris(OffsetDateTime heure) {
		return DateMetier.heureDeParis(heure);
	}

	private static GestionLibre gestionLibre(ParametreGestionLibre p) {
		return new GestionLibre(p.getMinimumParSupport(), p.getDefautMinimumParSupport(), paris(p.getModifieLe()));
	}

	private static Quota quota(QuotaNonCoteAv q) {
		return new Quota(q.getProfil(), q.getPartMinNonCotePct(), q.getPartFondsEurosPct(), paris(q.getModifieLe()),
				q.getDefautNonCotePct(), q.getDefautFondsEurosPct());
	}

	private static Contrat contrat(ContratGestion c) {
		return new Contrat(c.getNumeroContrat(), c.getProduit(), c.getMode(), c.getProfil(), paris(c.getChangeLe()));
	}

	@ExceptionHandler(CompteInaccessibleException.class)
	public ResponseEntity<Refus> inconnue() {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus(CompteService.CLIENTE_INCONNUE));
	}

	@ExceptionHandler({ TauxNonEnregistres.class, ProfilRequis.class, VersementImpossible.class, AllocationImpossible.class, SupportInadapte.class })
	public ResponseEntity<Refus> impossible(RuntimeException refus) {
		return ResponseEntity.status(HttpStatus.CONFLICT).body(new Refus(refus.getMessage()));
	}

}

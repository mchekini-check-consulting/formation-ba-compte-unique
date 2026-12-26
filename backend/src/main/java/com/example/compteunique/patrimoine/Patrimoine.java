package com.example.compteunique.patrimoine;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.example.compteunique.arrondi.Arrondi;
import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.credit.CreditsCliente;
import com.example.compteunique.credit.CreditsCliente.Credit;
import com.example.compteunique.credit.CreditsCliente.StatutCredit;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.livreta.MonLivretAService;
import com.example.compteunique.livreta.MonLivretAService.MonLivretA;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.ordres.OrdresService;
import com.example.compteunique.ordres.OrdresService.VersementEnCours;
import com.example.compteunique.patrimoine.CalculPatrimoine.Part;
import com.example.compteunique.patrimoine.CalculPatrimoine.Totaux;
import com.example.compteunique.suivi.SuiviEpargne;
import com.example.compteunique.suivi.SuiviEpargne.Valorisation;

/**
 * CU-356, CU-358, CU-364 : Mon patrimoine de la cliente connectée, aux valeurs du moment (aucun calcul de nuit, rien en
 * base). Chaque rubrique est lue à la source de la page de son produit, sans refaire son calcul :
 *
 * <ul>
 * <li>compte courant : solde de /comptes (CompteService) ;</li>
 * <li>Livret A : solde de /mon-livret-a (MonLivretAService) ;</li>
 * <li>PER et assurance vie : valeur et date de /suivi (SuiviEpargne), plus les versements débités pas encore exécutés
 * (OrdresService, TECH-08) ;</li>
 * <li>crédits : CreditsCliente (crédits signés, puis CU-370 à CU-372).</li>
 * </ul>
 *
 * Une source en erreur rend sa rubrique indisponible, sans totaux ni répartition ; les autres rubriques s'affichent.
 * Aucun montant dans les logs.
 */
@Service
@Loggable
public class Patrimoine {

	static final String INTERRUPTEUR = "patrimoine";

	private static final Logger log = LoggerFactory.getLogger(Patrimoine.class);

	/** Interrupteur FONCTIONNALITE_PATRIMOINE désactivé : la page n'existe pas. */
	public static class PatrimoineInactif extends RuntimeException {

		private static final long serialVersionUID = 1L;

		PatrimoineInactif() {
			super("Mon patrimoine n'est pas activé");
		}
	}

	/** Réponse de GET /patrimoine ; totaux vides (et répartition vide) si une rubrique est indisponible. */
	public record Vue(List<Rubrique> rubriques, Totaux totaux, List<Part> repartition) {
	}

	private final CompteService comptes;
	private final MonLivretAService livret;
	private final SuiviEpargne suivi;
	private final OrdresService ordres;
	private final CreditsCliente credits;
	private final PannesPatrimoine pannes;
	private final Fonctionnalites fonctionnalites;
	private final DateMetier dateMetier;

	public Patrimoine(CompteService comptes, MonLivretAService livret, SuiviEpargne suivi, OrdresService ordres,
			CreditsCliente credits, PannesPatrimoine pannes, Fonctionnalites fonctionnalites, DateMetier dateMetier) {
		this.comptes = comptes;
		this.livret = livret;
		this.suivi = suivi;
		this.ordres = ordres;
		this.credits = credits;
		this.pannes = pannes;
		this.fonctionnalites = fonctionnalites;
		this.dateMetier = dateMetier;
	}

	public Vue lire(String jetonSession) {
		if (!Boolean.TRUE.equals(fonctionnalites.etats().get(INTERRUPTEUR))) {
			throw new PatrimoineInactif();
		}
		// Sans session : 401. Seule la cliente de la session est lue, il n'y a pas d'autre cliente à demander.
		List<Compte> mesComptes = comptes.mesComptes(jetonSession);
		UUID cliente = mesComptes.stream().map(Compte::getCustomerId).findFirst().orElse(null);
		List<Rubrique> rubriques = List.of(
				rubrique(Categorie.COMPTE_COURANT, cliente, () -> mesComptes.stream().map(Patrimoine::compte).toList()),
				rubrique(Categorie.EPARGNE, cliente, () -> livretA(jetonSession)),
				rubrique(Categorie.PLACEMENTS, cliente, () -> placements(jetonSession, cliente)),
				rubrique(Categorie.CREDITS, cliente, () -> credits(cliente)));
		return new Vue(rubriques, CalculPatrimoine.totaux(rubriques), CalculPatrimoine.repartition(rubriques));
	}

	/** Une rubrique, lue à sa source ; sans compte courant, la cliente n'a aucun produit. */
	private Rubrique rubrique(Categorie categorie, UUID cliente, Supplier<List<Produit>> source) {
		if (cliente == null) {
			return new Rubrique(categorie, true, List.of());
		}
		try {
			pannes.verifier(cliente, categorie);
			return new Rubrique(categorie, true, source.get());
		} catch (ClienteNonConnecteeException e) {
			throw e;
		} catch (RuntimeException e) {
			log.warn("patrimoine : source {} indisponible ({})", categorie, e.getClass().getSimpleName());
			return new Rubrique(categorie, false, List.of());
		}
	}

	/** Solde affiché par la page du compte ; un solde que la page refuse d'afficher rend la rubrique indisponible. */
	static Produit compte(Compte c) {
		long centimes = c.getSoldeAffichable().orElseThrow(() -> new IllegalStateException("solde non affichable"));
		return Produit.simple(TypeProduit.COMPTE_COURANT, String.valueOf(c.getId()), c.getIbanMasque(),
				BigDecimal.valueOf(centimes, 2));
	}

	private List<Produit> livretA(String jetonSession) {
		return livret.lire(jetonSession).map(Patrimoine::livretA).stream().toList();
	}

	static Produit livretA(MonLivretA l) {
		return Produit.simple(TypeProduit.LIVRET_A, l.numero(), l.numero(), BigDecimal.valueOf(l.soldeCentimes(), 2));
	}

	private List<Produit> placements(String jetonSession, UUID cliente) {
		return suivi.valorisations(jetonSession).stream().map(v -> {
			pannes.verifierContrat(cliente, v.numeroContrat());
			return placement(v, ordres.versementsEnCours(v.numeroContrat()));
		}).toList();
	}

	/** Contrat à la valeur de /suivi, avec ses versements débités pas encore exécutés (aussi pour Mes comptes, CU-709). */
	static Produit placement(Valorisation v, List<VersementEnCours> versements) {
		BigDecimal enCours = Arrondi
				.euros(versements.stream().map(VersementEnCours::montant).reduce(BigDecimal.ZERO, BigDecimal::add));
		return new Produit(TypeProduit.valueOf(v.produit().name()), v.numeroContrat(), v.numeroContrat(), v.total(),
				v.dateValorisation(), enCours.signum() == 0 ? null : enCours, null, null, null, null,
				v.ouvertLe().toLocalDate());
	}

	private List<Produit> credits(UUID cliente) {
		LocalDate aujourdhui = dateMetier.aujourdhui();
		return credits.credits(cliente).stream().filter(c -> c.statut() != StatutCredit.RETRACTE)
				.map(c -> credit(c, aujourdhui)).toList();
	}

	/** Crédit : montant emprunté en attente des fonds, capital restant dû ensuite ; délai affiché tant qu'il court. */
	static Produit credit(Credit c, LocalDate aujourdhui) {
		boolean verses = c.statut() == StatutCredit.FONDS_VERSES;
		LocalDate fin = c.finRetractation() != null && !aujourdhui.isAfter(c.finRetractation()) ? c.finRetractation()
				: null;
		return new Produit(TypeProduit.CREDIT, c.reference(), c.reference(),
				verses ? c.capitalRestantDu() : c.montantEmprunte(), null, null, c.statut().name(), fin, c.mensualite(),
				c.prochaineEcheance(), null);
	}

}

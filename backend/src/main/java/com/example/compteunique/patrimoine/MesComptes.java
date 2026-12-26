package com.example.compteunique.patrimoine;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeDeGestion.LigneContrat;
import com.example.compteunique.livreta.MonLivretAService;
import com.example.compteunique.livreta.MonLivretAService.MonLivretA;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.ordres.OrdresService;
import com.example.compteunique.suivi.SuiviEpargne;

/**
 * CU-709 : « Mes comptes » de la cliente connectée : compte courant, Livret A, chaque assurance vie et chaque PER. Mêmes
 * sources et mêmes montants que {@link Patrimoine}, sans son interrupteur ; ici, un montant illisible ne touche que sa carte.
 * <p>
 * Pas de @Transactional : chaque lecture a sa propre transaction, une erreur de base sur un contrat ne rend pas les
 * suivantes inutilisables. Aucun montant ni numéro dans les logs.
 */
@Service
@Loggable
public class MesComptes {

	private static final Logger log = LoggerFactory.getLogger(MesComptes.class);

	/**
	 * Une carte ; id : ce qui ouvre sa page. montant vide : illisible. statut et misAJourLe : compte courant et Livret A ;
	 * dateValeur, enCoursInvestissement et ouvertLe : assurance vie et PER.
	 */
	public record Carte(TypeProduit type, String id, String reference, BigDecimal montant, String statut,
			OffsetDateTime misAJourLe, LocalDate dateValeur, BigDecimal enCoursInvestissement, LocalDate ouvertLe) {
	}

	/** Livret A ou liste des contrats illisible : pas de carte, on ne sait pas si la cliente en a. */
	public record Vue(List<Carte> cartes, boolean livretAIndisponible, boolean contratsIndisponibles) {
	}

	private final CompteService comptes;
	private final MonLivretAService livret;
	private final ModeDeGestion gestion;
	private final SuiviEpargne suivi;
	private final OrdresService ordres;
	private final PannesPatrimoine pannes;

	public MesComptes(CompteService comptes, MonLivretAService livret, ModeDeGestion gestion, SuiviEpargne suivi,
			OrdresService ordres, PannesPatrimoine pannes) {
		this.comptes = comptes;
		this.livret = livret;
		this.gestion = gestion;
		this.suivi = suivi;
		this.ordres = ordres;
		this.pannes = pannes;
	}

	public Vue lire(String jetonSession) {
		// Sans session : 401. Seule la cliente de la session est lue.
		List<Compte> mesComptes = comptes.mesComptes(jetonSession);
		if (mesComptes.isEmpty()) {
			return new Vue(List.of(), false, false);
		}
		UUID cliente = mesComptes.get(0).getCustomerId();
		List<Carte> cartes = new ArrayList<>(mesComptes.stream().map(c -> compte(cliente, c)).toList());
		Optional<Optional<MonLivretA>> livretA = lecture("Livret A", () -> {
			pannes.verifier(cliente, Categorie.EPARGNE);
			return livret.lire(jetonSession);
		});
		livretA.flatMap(l -> l).map(MesComptes::livretA).ifPresent(cartes::add);
		Optional<List<LigneContrat>> contrats = lecture("liste des contrats", () -> gestion.contratsDe(cliente));
		contrats.ifPresent(liste -> liste.forEach(c -> cartes.add(contrat(cliente, c))));
		return new Vue(cartes, livretA.isEmpty(), contrats.isEmpty());
	}

	private Carte compte(UUID cliente, Compte c) {
		BigDecimal solde = lecture("compte courant", () -> {
			pannes.verifier(cliente, Categorie.COMPTE_COURANT);
			return Patrimoine.compte(c).montant();
		}).orElse(null);
		return new Carte(TypeProduit.COMPTE_COURANT, String.valueOf(c.getId()), c.getIbanMasque(), solde, c.getStatut(),
				solde == null || c.isCloture() ? null : c.getSoldeMisAJourLe(), null, null, null);
	}

	private static Carte livretA(MonLivretA l) {
		return new Carte(TypeProduit.LIVRET_A, l.numero(), l.numero(), Patrimoine.livretA(l).montant(), null,
				l.soldeMisAJourLe(), null, null, null);
	}

	/** Valeur et argent en cours lus ensemble : l'un des deux illisible, aucun montant incomplet n'est affiché. */
	private Carte contrat(UUID cliente, LigneContrat c) {
		Optional<Produit> valeur = lecture("contrat", () -> {
			pannes.verifier(cliente, Categorie.PLACEMENTS);
			pannes.verifierContrat(cliente, c.numeroContrat());
			return Patrimoine.placement(suivi.valorisation(c), ordres.versementsEnCours(c.numeroContrat()));
		});
		return new Carte(TypeProduit.valueOf(c.produit().name()), c.numeroContrat(), c.numeroContrat(),
				valeur.map(Produit::montant).orElse(null), null, null, valeur.map(Produit::dateValeur).orElse(null),
				valeur.map(Produit::enCoursInvestissement).orElse(null),
				DateMetier.heureDeParis(c.ouvertLe()).toLocalDate());
	}

	/** Vide si la source est illisible ; une session fermée entre-temps reste un refus (401). */
	private static <T> Optional<T> lecture(String source, Supplier<T> lecture) {
		try {
			return Optional.of(lecture.get());
		} catch (ClienteNonConnecteeException e) {
			throw e;
		} catch (RuntimeException e) {
			log.warn("mes comptes : {} indisponible ({})", source, e.getClass().getSimpleName());
			return Optional.empty();
		}
	}

}

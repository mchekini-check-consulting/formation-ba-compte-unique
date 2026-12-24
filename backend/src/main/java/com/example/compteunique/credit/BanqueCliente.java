package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.example.compteunique.logging.Loggable;
import com.example.compteunique.patrimoine.Patrimoine;
import com.example.compteunique.patrimoine.Patrimoine.PatrimoineInactif;
import com.example.compteunique.patrimoine.Produit;
import com.example.compteunique.patrimoine.Rubrique;
import com.example.compteunique.patrimoine.TypeProduit;

/**
 * CU-602 : comptes et crédits signés de la cliente dans la banque, lus comme dans « Mon patrimoine ». À appeler avant
 * l'opération, jamais dans sa transaction : une source en panne ne doit pas empêcher d'enregistrer.
 */
@Service
@Loggable
public class BanqueCliente {

	/** cle : type et numéro du compte. */
	public record CompteBanque(String cle, TypeProduit type, String reference, BigDecimal solde) {
	}

	/** Crédit signé chez nous ; mensualite : vide si elle n'est pas connue. */
	public record CreditBanque(String reference, BigDecimal montant, BigDecimal mensualite) {
	}

	/** nonLus : produits dont la lecture a échoué. */
	public record Banque(List<CompteBanque> comptes, List<CreditBanque> credits, Set<TypeProduit> nonLus) {

		static final Banque ILLISIBLE = new Banque(List.of(), List.of(), Set.of(TypeProduit.values()));

		boolean creditsLus() {
			return !nonLus.contains(TypeProduit.CREDIT);
		}

		boolean comptesLus() {
			return nonLus.stream().allMatch(t -> t == TypeProduit.CREDIT);
		}

	}

	private final Patrimoine patrimoine;

	public BanqueCliente(Patrimoine patrimoine) {
		this.patrimoine = patrimoine;
	}

	/** Sans session : l'exception habituelle (401). */
	public Banque lire(String jetonSession) {
		List<Rubrique> rubriques;
		try {
			rubriques = patrimoine.lire(jetonSession).rubriques();
		} catch (PatrimoineInactif e) {
			return Banque.ILLISIBLE;
		}
		List<CompteBanque> comptes = new ArrayList<>();
		List<CreditBanque> credits = new ArrayList<>();
		Set<TypeProduit> nonLus = EnumSet.noneOf(TypeProduit.class);
		for (Rubrique r : rubriques) {
			if (!r.disponible()) {
				nonLus.addAll(switch (r.categorie()) {
					case COMPTE_COURANT -> Set.of(TypeProduit.COMPTE_COURANT);
					case EPARGNE -> Set.of(TypeProduit.LIVRET_A);
					case PLACEMENTS -> Set.of(TypeProduit.PER, TypeProduit.AV);
					case CREDITS -> Set.of(TypeProduit.CREDIT);
				});
			}
			for (Produit p : r.produits()) {
				if (p.type() == TypeProduit.CREDIT) {
					credits.add(new CreditBanque(p.reference(), p.montant(), p.mensualite()));
				} else {
					comptes.add(new CompteBanque(p.type() + ":" + p.id(), p.type(), p.reference(), p.montant()));
				}
			}
		}
		return new Banque(comptes, credits, nonLus);
	}

}

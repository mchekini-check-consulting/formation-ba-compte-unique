package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.credit.BanqueCliente.Banque;
import com.example.compteunique.credit.BanqueCliente.CompteBanque;
import com.example.compteunique.credit.BanqueCliente.CreditBanque;
import com.example.compteunique.patrimoine.Categorie;
import com.example.compteunique.patrimoine.Patrimoine;
import com.example.compteunique.patrimoine.Produit;
import com.example.compteunique.patrimoine.Rubrique;
import com.example.compteunique.patrimoine.TypeProduit;

// CU-602 : comptes et crédits signés lus comme dans « Mon patrimoine ».
class BanqueClienteTest {

	private final Patrimoine patrimoine = mock(Patrimoine.class);
	private final BanqueCliente banque = new BanqueCliente(patrimoine);

	private static Produit produit(TypeProduit type, String id, String montant, String mensualite) {
		return new Produit(type, id, "réf " + id, new BigDecimal(montant), null, null, null, null,
				mensualite == null ? null : new BigDecimal(mensualite), null, null);
	}

	@Test
	@DisplayName("Comptes et crédits signés séparés ; une rubrique en panne n'empêche pas de lire les autres")
	void lecture() {
		when(patrimoine.lire("jeton")).thenReturn(new Patrimoine.Vue(List.of(
				new Rubrique(Categorie.COMPTE_COURANT, true, List.of(produit(TypeProduit.COMPTE_COURANT, "12", "1240.50", null))),
				new Rubrique(Categorie.EPARGNE, false, List.of()),
				new Rubrique(Categorie.PLACEMENTS, false, List.of()),
				new Rubrique(Categorie.CREDITS, true, List.of(produit(TypeProduit.CREDIT, "5", "10000", "193.51")))), null, List.of()));
		Banque lue = banque.lire("jeton");
		assertThat(lue.comptes()).containsExactly(
				new CompteBanque("COMPTE_COURANT:12", TypeProduit.COMPTE_COURANT, "réf 12", new BigDecimal("1240.50")));
		assertThat(lue.credits()).containsExactly(new CreditBanque("réf 5", new BigDecimal("10000"), new BigDecimal("193.51")));
		assertThat(lue.nonLus()).containsExactlyInAnyOrder(TypeProduit.LIVRET_A, TypeProduit.PER, TypeProduit.AV);
		assertThat(lue.creditsLus()).isTrue();
		assertThat(lue.comptesLus()).isFalse();
	}

	@Test
	@DisplayName("Patrimoine désactivé : tout est illisible, sans erreur ; crédits en panne seuls : comptes lus ; sans session : 401")
	void pannes() {
		when(patrimoine.lire("jeton")).thenThrow(mock(Patrimoine.PatrimoineInactif.class));
		assertThat(banque.lire("jeton")).isEqualTo(Banque.ILLISIBLE);
		when(patrimoine.lire("credits")).thenReturn(new Patrimoine.Vue(List.of(new Rubrique(Categorie.CREDITS, false, List.of()),
				new Rubrique(Categorie.COMPTE_COURANT, false, List.of())), null, List.of()));
		assertThat(banque.lire("credits").creditsLus()).isFalse();
		when(patrimoine.lire(null)).thenThrow(new ClienteNonConnecteeException());
		assertThatThrownBy(() -> banque.lire(null)).isInstanceOf(ClienteNonConnecteeException.class);
	}

}

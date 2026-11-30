package com.example.compteunique.gestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.gestion.ModeDeGestion.Versement;
import com.example.compteunique.gestion.VersementLibre.VersementIndisponible;

// Décision PO du 30/11/2026 : versement depuis /gestion fermé tant que l'interrupteur « versement-libre » est désactivé.
class VersementLibreTest {

	private final ModeDeGestion gestion = mock(ModeDeGestion.class);
	private final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);
	private final VersementLibre versements = new VersementLibre(gestion, fonctionnalites);

	@Test
	@DisplayName("Interrupteur désactivé ou absent : versement refusé (409), aucun ordre créé")
	void refuse() {
		for (Map<String, Boolean> etats : List.of(Map.<String, Boolean>of(), Map.of("versement-libre", false))) {
			when(fonctionnalites.etats()).thenReturn(etats);
			assertThatThrownBy(() -> versements.verser("jeton", Produit.AV, UUID.randomUUID(), BigDecimal.TEN))
					.isInstanceOf(VersementIndisponible.class).hasMessageContaining("bientôt disponibles");
		}
		verify(gestion, never()).verser(any(), any(), any(), any());
		assertThat(new GestionController(gestion, versements).conflit(new VersementIndisponible()).getStatusCode().value())
				.isEqualTo(409);
	}

	@Test
	@DisplayName("Interrupteur activé : le versement est transmis")
	void accepte() {
		UUID id = UUID.randomUUID();
		Versement versement = new Versement(id, BigDecimal.TEN, List.of());
		when(fonctionnalites.etats()).thenReturn(Map.of("versement-libre", true));
		when(gestion.verser("jeton", Produit.AV, id, BigDecimal.TEN)).thenReturn(versement);
		assertThat(versements.verser("jeton", Produit.AV, id, BigDecimal.TEN)).isSameAs(versement);
	}

}

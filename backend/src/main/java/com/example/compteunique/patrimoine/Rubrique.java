package com.example.compteunique.patrimoine;

import java.util.List;

/** CU-356 : une rubrique de Mon patrimoine ; indisponible si sa source n'a pas pu être lue (produits vides). */
public record Rubrique(Categorie categorie, boolean disponible, List<Produit> produits) {
}

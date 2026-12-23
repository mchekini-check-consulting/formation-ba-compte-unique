package com.example.compteunique.clausedeces;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Une personne nommée dans une clause, telle que l'écran l'envoie et l'affiche. */
public record Beneficiaire(String nom, String prenom, LocalDate dateNaissance, BigDecimal quotePartPct) {
}

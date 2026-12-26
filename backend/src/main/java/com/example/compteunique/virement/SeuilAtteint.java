package com.example.compteunique.virement;

import java.util.Locale;

import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.DemandeRefusee;

/** CU-707 : virement impossible sans l'accord du conseiller ; l'écran propose alors une demande. Rien n'est débité. */
public class SeuilAtteint extends DemandeRefusee {

	private static final long serialVersionUID = 1L;

	/** Période du seuil ; de : « vos virements du jour », par : « 10 000 € par jour ». */
	public enum Seuil {
		JOUR("du jour", "par jour"), SEMAINE("de la semaine", "par semaine"), MOIS("du mois", "par mois");

		private final String de;
		private final String par;

		Seuil(String de, String par) {
			this.de = de;
			this.par = par;
		}
	}

	private final Seuil seuil;
	private final long totalCentimes;
	private final long seuilCentimes;

	SeuilAtteint(HttpStatus statut, Seuil seuil, long totalCentimes, long seuilCentimes, boolean termine) {
		super(statut, "Avec ce virement, vos virements " + seuil.de + " atteignent " + euros(totalCentimes) + ". À partir de "
				+ euros(seuilCentimes) + " " + seuil.par + ", votre conseiller doit donner son accord.", termine);
		this.seuil = seuil;
		this.totalCentimes = totalCentimes;
		this.seuilCentimes = seuilCentimes;
	}

	/** 1800000 -> « 18 000 € » ; 1000050 -> « 10 000,50 € » (espaces insécables). */
	static String euros(long centimes) {
		String entiers = String.format(Locale.ROOT, "%,d", centimes / 100).replace(',', '\u00a0');
		return entiers + (centimes % 100 == 0 ? "" : String.format(Locale.ROOT, ",%02d", centimes % 100)) + "\u00a0€";
	}

	public Seuil getSeuil() {
		return seuil;
	}

	public long getTotalCentimes() {
		return totalCentimes;
	}

	public long getSeuilCentimes() {
		return seuilCentimes;
	}

}

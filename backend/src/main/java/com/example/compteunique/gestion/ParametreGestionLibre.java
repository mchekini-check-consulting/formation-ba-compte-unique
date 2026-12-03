package com.example.compteunique.gestion;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// GL-01 (CU-525) : minimum par support d'une répartition en gestion libre (paramètre modifiable, PO du 03/12/2026).
@Entity
@Table(schema = "gestion", name = "parametre_gestion_libre")
public class ParametreGestionLibre {

	static final short UNIQUE = 1;

	@Id
	private short id;

	private BigDecimal minimumParSupport;

	/** CU-467 : valeur par défaut. */
	private BigDecimal defautMinimumParSupport;

	private OffsetDateTime modifieLe;

	protected ParametreGestionLibre() {
	}

	ParametreGestionLibre(BigDecimal minimum, OffsetDateTime le) {
		this.id = UNIQUE;
		this.defautMinimumParSupport = minimum;
		modifier(minimum, le);
	}

	void modifier(BigDecimal minimum, OffsetDateTime le) {
		this.minimumParSupport = minimum;
		this.modifieLe = le;
	}

	public BigDecimal getMinimumParSupport() {
		return minimumParSupport;
	}

	public BigDecimal getDefautMinimumParSupport() {
		return defautMinimumParSupport;
	}

	public OffsetDateTime getModifieLe() {
		return modifieLe;
	}

}

package com.example.compteunique.virement;

import java.time.OffsetDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** CU-707 : demande restée sans réponse, confiée à un autre conseiller (V86). */
@Entity
@Table(name = "changement_conseiller")
public class ChangementConseiller {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "demande_id", nullable = false, updatable = false)
	private Long demandeId;

	@Column(nullable = false, updatable = false, length = 100)
	private String ancien;

	@Column(nullable = false, updatable = false, length = 100)
	private String nouveau;

	@Column(name = "change_le", nullable = false, updatable = false)
	private OffsetDateTime changeLe;

	protected ChangementConseiller() {
	}

	ChangementConseiller(Long demandeId, String ancien, String nouveau, OffsetDateTime changeLe) {
		this.demandeId = demandeId;
		this.ancien = ancien;
		this.nouveau = nouveau;
		this.changeLe = changeLe;
	}

}

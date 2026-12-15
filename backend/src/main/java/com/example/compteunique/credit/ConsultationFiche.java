package com.example.compteunique.credit;

import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-357 : une ouverture de la fiche d'information d'une simulation ; cochee_le quand la case a été cochée (V59).
@Entity
@Table(schema = "credit", name = "consultation_fiche")
public class ConsultationFiche {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "customer_id", nullable = false)
	private UUID customerId;

	@Column(name = "simulation_id", nullable = false)
	private long simulationId;

	@Column(name = "version_fiche", nullable = false, length = 40)
	private String versionFiche;

	@Column(name = "ouverte_le", nullable = false)
	private OffsetDateTime ouverteLe;

	@Column(name = "cochee_le")
	private OffsetDateTime cocheeLe;

	protected ConsultationFiche() {
	}

	ConsultationFiche(UUID customerId, long simulationId, String versionFiche, OffsetDateTime ouverteLe) {
		this.customerId = customerId;
		this.simulationId = simulationId;
		this.versionFiche = versionFiche;
		this.ouverteLe = ouverteLe;
	}

	void cocher(OffsetDateTime le) {
		this.cocheeLe = le;
	}

	public Long getId() {
		return id;
	}

	public String getVersionFiche() {
		return versionFiche;
	}

	public OffsetDateTime getOuverteLe() {
		return ouverteLe;
	}

	public OffsetDateTime getCocheeLe() {
		return cocheeLe;
	}

}

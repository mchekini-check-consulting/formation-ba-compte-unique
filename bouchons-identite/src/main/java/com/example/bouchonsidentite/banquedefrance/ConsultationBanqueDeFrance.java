package com.example.bouchonsidentite.banquedefrance;

import java.time.OffsetDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-373 critère 2 : une ligne du journal de test (table créée par
// db/migration/V5__consultations_banque_de_france.sql), toujours marquée « simulée ». Aucune identité conservée.
@Entity
@Table(name = "consultation_banque_de_france")
public class ConsultationBanqueDeFrance {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "consultation_id", nullable = false, length = 64, unique = true)
	private String consultationId;

	@Column(name = "demande_id", nullable = false, length = 64)
	private String demandeId;

	@Enumerated(EnumType.STRING)
	@Column(name = "cas_de_test", nullable = false, length = 20)
	private CasBanqueDeFrance casDeTest;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 30)
	private ResultatBanqueDeFrance resultat;

	@Column(nullable = false)
	private boolean simulee;

	@Column(name = "consulte_le", nullable = false)
	private OffsetDateTime consulteLe;

	protected ConsultationBanqueDeFrance() {
	}

	public ConsultationBanqueDeFrance(String consultationId, String demandeId, CasBanqueDeFrance casDeTest,
			ResultatBanqueDeFrance resultat, OffsetDateTime consulteLe) {
		this.consultationId = consultationId;
		this.demandeId = demandeId;
		this.casDeTest = casDeTest;
		this.resultat = resultat;
		this.simulee = true;
		this.consulteLe = consulteLe;
	}

	public Long getId() {
		return id;
	}

	public String getConsultationId() {
		return consultationId;
	}

	public String getDemandeId() {
		return demandeId;
	}

	public CasBanqueDeFrance getCasDeTest() {
		return casDeTest;
	}

	public ResultatBanqueDeFrance getResultat() {
		return resultat;
	}

	public boolean isSimulee() {
		return simulee;
	}

	public OffsetDateTime getConsulteLe() {
		return consulteLe;
	}

}

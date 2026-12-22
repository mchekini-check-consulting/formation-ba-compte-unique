package com.example.compteunique.execution;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.test.util.ReflectionTestUtils;

// CU-377 : tables du module Exécution simulées en mémoire.
final class DepotsExecution {

	final ExecutionDuJourRepository jours = mock(ExecutionDuJourRepository.class);
	final OrdreNetRepository nets = mock(OrdreNetRepository.class);
	final ExecutionOrdreRepository executions = mock(ExecutionOrdreRepository.class);
	final OrdreNonExecuteRepository nonExecutes = mock(OrdreNonExecuteRepository.class);
	final ArbitrageEnAttenteRepository enAttente = mock(ArbitrageEnAttenteRepository.class);
	final ScenarioSocieteGestionRepository scenarios = mock(ScenarioSocieteGestionRepository.class);

	final Map<LocalDate, ExecutionDuJour> baseJours = new HashMap<>();
	final List<OrdreNet> baseNets = new ArrayList<>();
	final List<ExecutionOrdre> baseExecutions = new ArrayList<>();
	final List<OrdreNonExecute> baseNonExecutes = new ArrayList<>();
	final List<ArbitrageEnAttente> baseEnAttente = new ArrayList<>();
	private ScenarioSocieteGestion scenario;

	DepotsExecution() {
		when(jours.ouvrir(any(), any(), any())).thenAnswer(appel -> {
			LocalDate jour = appel.getArgument(0);
			if (baseJours.containsKey(jour)) {
				return 0;
			}
			ExecutionDuJour e = new ExecutionDuJour();
			ReflectionTestUtils.setField(e, "id", (long) baseJours.size() + 1);
			ReflectionTestUtils.setField(e, "dateMetier", jour);
			ReflectionTestUtils.setField(e, "debut", appel.getArgument(2));
			baseJours.put(jour, e);
			return 1;
		});
		when(jours.findByDateMetier(any())).thenAnswer(appel -> Optional.ofNullable(baseJours.get(appel.getArgument(0))));
		when(jours.count()).thenAnswer(appel -> (long) baseJours.size());
		when(jours.findTop10ByOrderByIdDesc()).thenAnswer(appel -> List.copyOf(baseJours.values()));
		when(nets.save(any())).thenAnswer(appel -> garder(baseNets, appel.getArgument(0)));
		when(executions.save(any())).thenAnswer(appel -> garder(baseExecutions, appel.getArgument(0)));
		when(nonExecutes.save(any())).thenAnswer(appel -> garder(baseNonExecutes, appel.getArgument(0)));
		when(enAttente.save(any())).thenAnswer(appel -> garder(baseEnAttente, appel.getArgument(0)));
		when(enAttente.findAllByOrderByDepuisDesc()).thenAnswer(appel -> List.copyOf(baseEnAttente));
		when(nets.findByExecutionIdOrderByCodeSupport(any())).thenAnswer(appel -> List.copyOf(baseNets));
		when(executions.findByExecutionIdOrderByNumeroContratAscCodeSupportAsc(any()))
				.thenAnswer(appel -> List.copyOf(baseExecutions));
		when(nonExecutes.findByExecutionIdOrderById(any())).thenAnswer(appel -> List.copyOf(baseNonExecutes));
		when(executions.findByOrdreIdIn(any())).thenAnswer(appel -> {
			Collection<UUID> ids = appel.getArgument(0);
			return baseExecutions.stream().filter(e -> ids.contains(e.getOrdreId())).toList();
		});
		when(executions.findByEvenementIdIn(any())).thenAnswer(appel -> {
			Collection<UUID> ids = appel.getArgument(0);
			return baseExecutions.stream().filter(e -> ids.contains(e.getEvenementId())).toList();
		});
		when(scenarios.findById(any())).thenAnswer(appel -> Optional.ofNullable(scenario));
		when(scenarios.save(any())).thenAnswer(appel -> {
			scenario = appel.getArgument(0);
			return scenario;
		});
	}

	private static <T> T garder(List<T> base, T element) {
		base.add(element);
		return element;
	}

}

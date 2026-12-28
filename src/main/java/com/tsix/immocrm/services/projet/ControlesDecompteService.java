package com.tsix.immocrm.services.projet;

import com.tsix.immocrm.domain.projet.ControleDecompte;
import com.tsix.immocrm.dto.common.PageDto;
import com.tsix.immocrm.dto.projet.AnomalieDto;
import com.tsix.immocrm.dto.projet.ControleDecompteDto;
import com.tsix.immocrm.dto.projet.ControlesDecomptesDto;
import com.tsix.immocrm.entities.prj.PrjWorkingOut;
import com.tsix.immocrm.exceptions.InvalidRequestException;
import com.tsix.immocrm.repositories.prj.PrjWorkingOutRepository;
import com.tsix.immocrm.services.perimetre.PerimetreProjetService;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** Contrôles des décomptes (FEATURE-mcp-decomptes.md, lot A) : lecture seule, aucun recalcul écrit. */
@Service
@Transactional(readOnly = true)
public class ControlesDecompteService {

    private static final Comparator<ChargementControles.Analyse> ORDRE_LISTE = Comparator
            .comparing(ChargementControles.Analyse::date, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(a -> a.controle().code(), Comparator.nullsFirst(Comparator.naturalOrder()))
            .reversed();

    private final DecomptesProjetService decomptes;
    private final PrjWorkingOutRepository repo;
    private final PerimetreProjetService perimetre;
    private final ChargementControles chargement;

    public ControlesDecompteService(DecomptesProjetService decomptes, PrjWorkingOutRepository repo,
                                    PerimetreProjetService perimetre, ChargementControles chargement) {
        this.decomptes = decomptes;
        this.repo = repo;
        this.perimetre = perimetre;
        this.chargement = chargement;
    }

    public ControleDecompteDto controle(UUID id) {
        PrjWorkingOut w = decomptes.visible(id);
        return chargement.analyser(Set.of(w.getPrjMarket().getId())).stream()
                .filter(a -> a.controle().decompteId().equals(id)).findFirst().orElseThrow().controle();
    }

    public ControlesDecomptesDto controles(FiltresDecomptes filtres, ControleDecompte.Gravite gravite,
                                           Set<ControleDecompte.Code> codes, int page, int size) {
        if (page < 0 || size < 1) {
            throw new InvalidRequestException("page doit être ≥ 0 et size ≥ 1");
        }
        Set<UUID> projets = perimetre.restreindre(filtres.projetIds());
        List<PrjWorkingOut> trouves = projets.isEmpty() ? List.of()
                : repo.findAll(DecomptesProjetService.specification(filtres, projets));
        Set<UUID> ids = trouves.stream().map(PrjWorkingOut::getId).collect(Collectors.toSet());
        Set<UUID> lots = trouves.stream().map(w -> w.getPrjMarket().getId()).collect(Collectors.toSet());
        Predicate<AnomalieDto> garde = a -> (gravite == null || a.gravite() == gravite)
                && (codes == null || codes.isEmpty() || codes.contains(a.code()));
        List<ChargementControles.Analyse> gardees = chargement.analyser(lots).stream()
                .filter(a -> ids.contains(a.controle().decompteId()))
                .map(a -> new ChargementControles.Analyse(a.date(), a.controle().restreint(garde)))
                .filter(a -> !a.controle().anomalies().isEmpty())
                .sorted(ORDRE_LISTE).toList();
        Map<String, Integer> parCode = new TreeMap<>();
        gardees.forEach(a -> a.controle().anomalies().stream().map(x -> x.code().name()).distinct()
                .forEach(c -> parCode.merge(c, 1, Integer::sum)));
        int debut = (int) Math.min((long) page * size, gardees.size());
        int fin = (int) Math.min((long) debut + size, gardees.size());
        List<ControleDecompteDto> contenu = gardees.subList(debut, fin).stream()
                .map(ChargementControles.Analyse::controle).toList();
        return new ControlesDecomptesDto(trouves.size(), parCode,
                PageDto.of(new PageImpl<>(contenu, PageRequest.of(page, size), gardees.size())));
    }
}

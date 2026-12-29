package com.tsix.immocrm.services.projet;

import com.tsix.immocrm.dto.projet.ActionDecompte;
import com.tsix.immocrm.dto.projet.AnomalieDto;
import com.tsix.immocrm.dto.projet.DecompteDetailDto;
import com.tsix.immocrm.dto.projet.EnregistrerDecompteRequest;
import com.tsix.immocrm.dto.projet.SimulationDecompteDto;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import java.util.List;
import java.util.UUID;

/** Aperçu d'un enregistrement (FEATURE-mcp-decomptes.md, lot D) : le vrai enregistrement, puis annulation. */
@Service
public class SimulationDecompteService {

    private final DecomptesProjetService lecture;
    private final ActionsDecompteService actions;
    private final ControlesDecompteService controles;
    private final EntityManager em;

    public SimulationDecompteService(DecomptesProjetService lecture, ActionsDecompteService actions,
                                     ControlesDecompteService controles, EntityManager em) {
        this.lecture = lecture;
        this.actions = actions;
        this.controles = controles;
        this.em = em;
    }

    /**
     * Transaction d'écriture : elle lit la source, pas la copie, et les trois services la rejoignent.
     * Avec {@code action}, c'est elle qui est simulée et {@code demande} est ignorée.
     */
    @Transactional
    public SimulationDecompteDto simuler(UUID id, EnregistrerDecompteRequest demande, ActionDecompte action) {
        // Avant tout le reste : aucune sortie, même par exception, ne peut plus valider.
        TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        DecompteDetailDto avant = lecture.decompte(id);
        List<AnomalieDto> anomaliesAvant = controles.controle(id).anomalies();
        em.clear();
        DecompteDetailDto apres = switch (action) {
            case null -> actions.enregistrer(id, demande);
            case RECALCUL -> actions.recalculer(id);
            case CUMULS -> actions.rechargerCumuls(id);
            case DERNIER -> actions.definirDernier(id);
        };
        // Les contrôles doivent relire les valeurs arrondies par la base, pas les entités encore en mémoire.
        em.flush();
        em.clear();
        return new SimulationDecompteDto(avant, apres, anomaliesAvant, controles.controle(id).anomalies());
    }
}

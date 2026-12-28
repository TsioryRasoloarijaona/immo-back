package com.tsix.immocrm.services.projet;

import com.tsix.immocrm.domain.projet.CalculDecompte;
import com.tsix.immocrm.domain.projet.CalculDecompte.Assurance;
import com.tsix.immocrm.domain.projet.CalculDecompte.Ligne;
import com.tsix.immocrm.domain.projet.CalculDecompte.Precedents;
import com.tsix.immocrm.domain.projet.CalculDecompte.Taux;
import com.tsix.immocrm.entities.prj.PrjWorkingOut;
import com.tsix.immocrm.entities.prj.PrjWorkingOutLine;
import com.tsix.immocrm.entities.prj.PrjWorkingOutLineExtra;
import com.tsix.immocrm.entities.prj.PrjWorkingOutRetainedLine;
import com.tsix.immocrm.entities.prj.PrjWorkingOutStockLine;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/** Seule construction de l'entrée de {@link CalculDecompte} depuis un décompte stocké (enregistrement et contrôles). */
public final class EntreeCalculDecompte {

    private EntreeCalculDecompte() {
    }

    /** Enfants d'un décompte, lus d'un coup. */
    public record Enfants(List<PrjWorkingOutLine> lignes, List<PrjWorkingOutLineExtra> extras,
                          List<PrjWorkingOutStockLine> approvisionnements, List<PrjWorkingOutRetainedLine> retenues) {
    }

    public static CalculDecompte.Entree de(PrjWorkingOut w, Enfants e, Precedents precedents, BigDecimal avancesDuLot) {
        return new CalculDecompte.Entree(
                e.lignes().stream().map(l -> new Ligne(l.getQuantity(), l.getUnitPriceHT(), l.getFodecRatio(), l.getVatRatio()))
                        .toList(),
                e.extras().stream().map(x -> new Ligne(x.getQuantity(), x.getUnitPriceHT(), x.getFodecRatio(), x.getVatRatio()))
                        .toList(),
                e.approvisionnements().stream()
                        .map(s -> new Ligne(s.getQuantity(), s.getUnitPriceHT(), s.getFodecRatio(), s.getVatRatio())).toList(),
                e.retenues().stream().map(PrjWorkingOutRetainedLine::getAmount).filter(Objects::nonNull)
                        .reduce(BigDecimal.ZERO, BigDecimal::add),
                precedents, avancesDuLot,
                new Taux(Boolean.TRUE.equals(w.getAdvanceBasedOnAmount()), w.getAdvanceRatio(), w.getAdvanceAmount()),
                new Taux(Boolean.TRUE.equals(w.getWarrantyBasedOnAmount()), w.getWarrantyRatio(), w.getWarrantyAmount()),
                new Taux(Boolean.TRUE.equals(w.getProrataBasedOnAmount()), w.getProportionRatio(), w.getProportionAmount()),
                new Assurance(new Taux(Boolean.TRUE.equals(w.getDecBasedOnAmount()), w.getInsuranceDECRatio(),
                        w.getInsuranceDECAmount()), w.getInsuranceDECAmountMax(), w.getInsuranceDECRest()),
                new Assurance(new Taux(Boolean.TRUE.equals(w.getTrcBasedOnAmount()), w.getInsuranceTRCRatio(),
                        w.getInsuranceTRCAmount()), w.getInsuranceTRCAmountMax(), w.getInsuranceTRCRest()),
                w.getWorkingOutAdvanceAmount(), w.getProrataRefundAmount(), w.getStockPileRatio(), w.getStockAmountOld(),
                w.getStockAmountOldHT(), w.getFluctuations(), w.getFluctuationsHT(), w.getFluctuationsOld(),
                w.getFluctuationsOldHT());
    }
}

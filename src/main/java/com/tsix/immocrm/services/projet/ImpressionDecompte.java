package com.tsix.immocrm.services.projet;

import com.tsix.immocrm.dto.projet.DecompteDetailDto;

/** Tout ce que les trois impressions d'un décompte lisent, chargé une fois (FEATURE-imp3-impression-decomptes.md R4). */
public record ImpressionDecompte(DecompteDetailDto fiche) {

    public String code() {
        return fiche.decompte().code();
    }
}

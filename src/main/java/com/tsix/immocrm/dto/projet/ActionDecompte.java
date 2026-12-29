package com.tsix.immocrm.dto.projet;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Action d'un décompte à simuler : recalcul depuis le lot, cumuls rechargés, ou décompte final.")
public enum ActionDecompte {
    RECALCUL, CUMULS, DERNIER
}

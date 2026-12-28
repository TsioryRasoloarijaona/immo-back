# ControlesDecompteController

## controle

Relit le décompte et tout son lot (décomptes de numéro inférieur, bordereau, factures, avances) et recalcule ses montants avec le même calcul que l'enregistrement, sans rien écrire. Anomalies triées ERREUR d'abord. Codes ERREUR : QUANTITE_ANTERIEURE, QUANTITE_PERIODE, MONTANT (tolérance 0,05), LIGNE_BORDEREAU, ORDRE, FACTURE_DIFFERENTE, TROP_REGLE ; codes A_VERIFIER : DEPASSEMENT_MARCHE, QUANTITE_NEGATIVE, PRIX_DIFFERENT, RG_CUMULEE, RETENUE_MANUELLE, NET_NEGATIF, NET_SANS_DETAIL, DECOMPTE_VIDE, REGULARISATION, NON_FACTURE, TVA_INHABITUELLE, EXTRA_REPETE. 404 dans les mêmes cas que la fiche `GET /api/projet/decomptes/{id}`. Voir `instructions/FEATURE-mcp-decomptes.md`.

## controles

Mêmes filtres et même périmètre que la liste `GET /api/projet/decomptes`. `controles` compte les décomptes retenus par ces filtres ; `gravite` et `codes` ne gardent ensuite que les anomalies voulues, et seuls les décomptes qui en gardent au moins une sont paginés (date puis code décroissants). `parCode` compte, par code, les décomptes qui le portent après ce filtre. Les contrôles d'un décompte tiennent compte de tous les décomptes de son lot, même hors filtres.

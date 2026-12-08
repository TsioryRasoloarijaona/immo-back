# ImpressionsDecaissementController

## lister

États OMRAN (`AdmReportData` de la fiche règlement débit) imprimables pour un décaissement, dans l'ordre OMRAN : `fiche` (FICHE), `piece-reglement` (PIECE DE REGLEMENT), `recu` (RECU), `proposition` (PROPOSITION DE PAIEMENT). Tous gardés par le droit `Yes.Stl.Front.Debit.SettlementList.toolPrint` ; droit absent → liste vide, jamais 403. Le décaissement doit être lisible par la fiche `GET /api/tresorerie/decaissements/{id}` : mêmes refus, même ordre (403 droit d'écran, puis 404 inconnu ou hors périmètre). Voir `instructions/FEATURE-imp2-impression-reglements.md`.

## imprimer

Ordre des refus : refus de la fiche (403 droit d'écran, 404 inconnu ou hors périmètre) → 404 code non proposé (dont `cras`, hors lot) → 403 droit d'impression absent. Nom du fichier : `<code>-<référence du règlement>.pdf`, `/` remplacé par `-`. Montants relus en base ; seul « Montant affecté » (somme des affectations) est calculé. Pied « Edité le … / Page n / m » sur `fiche` seulement.

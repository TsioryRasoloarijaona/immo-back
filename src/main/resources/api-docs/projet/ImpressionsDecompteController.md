# ImpressionsDecompteController

## lister

États OMRAN (`AdmReportData` du suivi des marchés) imprimables pour un décompte, dans l'ordre OMRAN : `comparatif` (Tableau comparatif des quantités et des dépenses exécutés et prévues), `cumul-groupes` (CUMUL HT PAR GROUPE), `fiche` (FICHE). Tous gardés par le droit `Yes.Prj.Front.Market.MarketMonitoringList.toolPrint` ; droit absent → liste vide, jamais 403. Le décompte doit être lisible par la fiche `GET /api/projet/decomptes/{id}` : 404 s'il est inconnu ou hors des projets habilités. Voir `instructions/FEATURE-imp3-impression-decomptes.md`.

## imprimer

Ordre des refus : 404 décompte inconnu ou hors périmètre → 404 code non proposé → 403 droit d'impression absent. Nom du fichier : `<code>-<code du décompte>.pdf` (`/` remplacé par `-`), `<code>.pdf` si le décompte n'a pas de code. Les cumuls portent sur les décomptes du même lot jusqu'au numéro imprimé (un ancien décompte montre son état à sa date). `comparatif` est en paysage et regroupe à la fin, sous « Sans chapitre », les lignes du marché sans chapitre. Pied « Edité le … / Page n / m » sur les trois états.

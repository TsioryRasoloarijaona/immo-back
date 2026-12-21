# ImpressionsLotController

## lister

États OMRAN (`AdmReportData` de la fiche lot) imprimables pour un lot, dans l'ordre OMRAN (`Sorting`) : `fiche` (FICHE LOT : en-tête, général, suivi, dates, autres, historique ; mêmes montants que `GET /api/projet/lots/{id}` et `/suivi`), `comparatif` (Tableau comparatif des quantités et des dépenses exécutés et prévues), `etat-paiements` (ETAT DES PAIEMENTS), `bordereau`, `bordereau-vierge`, `bordereau-estimatif`, `bordereau-estimatif-vierge` (BORDEREAU DES PRIX du lot : arbre chapitres / lignes, Total HT de chapitre, pied Total HT / TVA / TTC ; vierge = sans prix ni totaux ; estimatif = lignes estimatives). Un état lié à l'entité du lot (`StrReport`) n'est proposé que s'il est aussi lié à son statut courant (`StrStatusReport`) : un lot multi-fournisseurs, dont les statuts n'ont aucun lien, n'a que les états non liés à son entité. Un état non lié à l'entité est toujours proposé. Tous gardés par le droit `Yes.Prj.Front.Market.MarketMonitoringList.toolPrint` ; droit absent → liste vide, jamais 403. Le lot doit être lisible par la fiche `GET /api/projet/lots/{id}` : 404 s'il est inconnu ou hors périmètre. Voir `instructions/FEATURE-imp6-impression-lots.md`.

## imprimer

Ordre des refus : 404 lot inconnu ou hors périmètre → 404 code inconnu ou masqué par le statut du lot → 403 droit d'impression absent. Nom du fichier : `<code>-<code du lot>.pdf` (`/` remplacé par `-`). Pied « Edité le … / Page n / m ».

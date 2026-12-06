"""Check that the selector catalog, planner catalog and question banks agree."""
from __future__ import annotations

from pathlib import Path
from unittest.mock import patch

import assessment_service
import certification_selector.catalog as selector_catalog
from license_planner import catalog as planner_catalog


def catalog_problems(selector_path: Path = selector_catalog.CATALOG_PATH,
                     planner_path: Path = planner_catalog.CATALOG_PATH,
                     questionnaire_dir: Path = assessment_service.QUESTIONNAIRE_DIR) -> list[str]:
    """Return one message per disagreement, each naming the certification ID; empty when consistent.

    Every enabled selector ID needs a planner entry, a bank map entry, an existing bank file inside
    ``questionnaire_dir`` and a bank that passes the service's own validation for the planner topics.
    """
    enabled = [item.id for item in selector_catalog.load_certifications(selector_path)]
    planner = planner_catalog.load_certifications(planner_path)
    problems: list[str] = []
    bank_map = None
    map_path = questionnaire_dir / "question_banks.json"
    with patch.object(assessment_service, "QUESTIONNAIRE_DIR", questionnaire_dir):
        for certification_id in enabled:
            if certification_id not in planner:
                problems.append(f"{certification_id}: enabled in selector catalog but missing from planner catalog")
                continue
            try:
                if bank_map is None:
                    bank_map = assessment_service._read_json_source(map_path, "question bank map", certification_id)
                candidate, _ = assessment_service._bank_path(bank_map, certification_id)
                document = assessment_service._read_json_source(candidate, "question bank", certification_id)
                assessment_service._validated_snapshot(document, certification_id, planner[certification_id].topics)
            except assessment_service.AssessmentConfigurationError as error:
                problems.append(f"{certification_id}: {error}")
    return problems

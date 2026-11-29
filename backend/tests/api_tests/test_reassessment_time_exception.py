from datetime import datetime, timedelta
import json
import unittest
from unittest.mock import patch
from urllib.parse import urlencode

import api_service
from schedule_adjuster.csv_io import parse_schedule_rows, render_schedule_csv
from schedule_adjuster.reassessment_agent import ReassessmentAgent
from tests.api_tests import test_reassessment as reassessment_fixtures


class HomogeneousTimeExceptionApiTests(unittest.TestCase):
    def setUp(self):
        self.fixture = reassessment_fixtures.ReassessmentApiTests('test_preview_is_read_only_and_commit_matches_preview')
        self.addCleanup(self.fixture.doCleanups)
        self.fixture.setUp()
        self.topics = sorted({q['topic'] for q in self.fixture.questions})
        self.rows = []
        for i, topic in enumerate(self.topics):
            start = datetime(2026, 12, (2, 3, 4, 7)[i//2], 19+i%2)
            self.rows.append({'schedule_id': f'study-{i+1}', 'start_date': start.strftime('%Y/%m/%d/%H/%M'),
                              'end_date': (start+timedelta(minutes=60)).strftime('%Y/%m/%d/%H/%M'), 'topic': topic})
        self.rows.append({'schedule_id': 'external-1', 'start_date': '2026/12/03/16/00', 'end_date': '2026/12/03/17/00', 'topic': '외부 일정'})
        self.plan = self.fixture.store.create(render_schedule_csv(parse_schedule_rows(self.rows)), datetime(2026, 12, 10),
                                               preparation_start=datetime(2026, 12, 1), availability=self.fixture.context)

    def payload(self, high):
        p = self.fixture.payload(schedule_csv_file=self.plan, schedules=self.rows, keep_schedule_ids=[], first_new_study_id='study-9')
        if high:
            for r in p['assessment_results']['results']:
                r.update(user_answer=r['correct_answer'], is_correct=True)
        return p

    def replies(self, high, minutes):
        p = {'topic_minutes': {t: minutes for t in self.topics}, 'rationale': '모든 토픽의 점수 구간이 같아 기존 시간대 안에서 분량 조정'}
        if high:
            p['review_sessions'] = [{'topic': t, 'minutes': minutes, 'reason': '고득점 토픽의 1회 복습'} for t in self.topics]
        else:
            p['weak_topic_allocations'] = [{'topic': t, 'minutes': minutes, 'review_minutes': 15, 'reason': '원본 잔여와 진단을 고려한 분량'} for t in self.topics]
        return [{'status': 'completed', 'output': [{'type': 'function_call', 'call_id': f'budget-{i}', 'name': 'propose_topic_budgets',
                                                   'arguments': json.dumps(p)}]} for i in range(4)]

    def run_case(self, high, minutes):
        payload = self.payload(high)
        before = self.fixture.files()
        with patch.object(api_service, 'ReassessmentAgent', ReassessmentAgent), \
             patch('schedule_adjuster.reassessment_agent.load_api_key', return_value='synthetic'), \
             patch('schedule_adjuster.reassessment_agent.load_model', return_value='test-model'), \
             patch('schedule_adjuster.reassessment_agent.create_response', side_effect=self.replies(high, minutes)) as model:
            status, preview = self.fixture.call('/schedules/adjust', payload)
            self.assertEqual(self.fixture.files(), before)
            if status != 200:
                return status, preview
            adjusted = preview.get('time_adjustment')
            self.assertEqual(adjusted is not None, minutes < 60)
            if adjusted:
                self.assertEqual((adjusted['before_minutes'], adjusted['after_minutes']), (480, minutes*8))
                self.assertEqual(adjusted['score_group'], 'all_high' if high else 'all_low')
            self.assertIn(self.rows[-1], preview['schedules'])
            calls = model.call_count
            status, saved = self.fixture.call('/schedules/adjust', payload | {'commit': True,
                'previewed_schedules': preview['schedules'], 'preview_token': preview['preview_token']})
            self.assertEqual(status, 200, saved)
            self.assertEqual(model.call_count, calls)
            self.assertEqual(saved['schedules'], preview['schedules'])
            self.assertEqual(saved.get('time_adjustment'), adjusted)
            status, readback = self.fixture.call('/study-plans?' + urlencode({'schedule_csv_file': self.plan}))
            self.assertEqual(status, 200)
            self.assertEqual(readback['plans'][0]['schedules'], preview['schedules'])
            return 200, preview

    def test_all_high_conservation_conflict_can_preview_save_and_read_reduced_plan(self):
        status, body = self.run_case(True, 30)
        self.assertEqual(status, 200, body)

    def test_all_low_smaller_plan_can_preview_save_and_read_with_exception(self):
        status, body = self.run_case(False, 30)
        self.assertEqual(status, 200, body)

    def test_all_low_no_conflict_preserves_total_without_exception(self):
        status, body = self.run_case(False, 60)
        self.assertEqual(status, 200, body)

    def test_all_low_increase_stays_rejected_and_files_unchanged(self):
        status, body = self.run_case(False, 75)
        self.assertEqual(status, 502, body)

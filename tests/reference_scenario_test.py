"""표준모델의 수량·데이터 품질·보정 규칙을 실행으로 검증한다.

제품 코드가 아니라 구현 전에 규칙의 모순을 찾기 위한 실행 가능한 명세다.
Phase 1의 Java 구현은 같은 시나리오를 통과해야 한다.
"""

import json
import math
import unittest
from datetime import datetime, timedelta
from pathlib import Path

SCENARIO = json.loads(
    (Path(__file__).parents[1] / "fixtures" / "reference-scenario.json").read_text(encoding="utf-8")
)


def at(clock):
    return datetime.fromisoformat(f"{SCENARIO['date']}T{clock}")


def available_minutes(slot_start, slot_end, actual_start, actual_end=None, paused_minutes=0):
    """DQ-05: 시간대의 가동 가능 분."""
    end = min(slot_end, actual_end) if actual_end else slot_end
    overlap_minutes = max(0, (end - max(slot_start, actual_start)).total_seconds() / 60)
    return max(0, overlap_minutes - paused_minutes)


def allowed_shots(elapsed_sec, std_cycle_sec, factor):
    """DQ-03, Q-04: 경과시간으로 설명 가능한 최대 증분."""
    return math.ceil(elapsed_sec / std_cycle_sec) * factor


def shot_delta(previous, current, counter_max=None, elapsed_sec=0, std_cycle_sec=30, factor=1.5):
    """Q-02, Q-03, Q-04: 누적 카운터에서 증분과 발견 사항을 계산한다."""
    if current >= previous:
        return current - previous, None
    if counter_max is not None:
        rollover_delta = counter_max - previous + current + 1
        if rollover_delta <= allowed_shots(elapsed_sec, std_cycle_sec, factor):
            return rollover_delta, None
    return 0, "COUNTER_RESET"


def is_count_spike(delta, elapsed_sec, std_cycle_sec, factor):
    """DQ-03: 경과시간으로 설명되지 않는 증분인지 판단한다."""
    return delta > allowed_shots(elapsed_sec, std_cycle_sec, factor)


def shots_before(moment, start, cycle_sec):
    """시뮬레이터 카운터: 시작 시각부터 cycle_sec마다 1숏, moment 직전까지의 합계."""
    if moment <= start:
        return 0
    return math.ceil((moment - start).total_seconds() / cycle_sec)


def run_scenario():
    """3초 주기 수집과 단절을 재현하고 처리 시각 기준으로 시간대를 집계한다(Q-11)."""
    start, end = at(SCENARIO["actualStart"]), at(SCENARIO["end"])
    outage_from, outage_to = at(SCENARIO["outage"]["from"]), at(SCENARIO["outage"]["to"])
    cycle, sample = SCENARIO["stdCycleSec"], SCENARIO["sampleSec"]
    cavity, factor = SCENARIO["activeCavityCount"], SCENARIO["spikeFactor"]

    buckets, gaps, spikes = {}, [], []
    previous_time, previous_counter = start, 0
    moment = start + timedelta(seconds=sample)
    while moment < end:
        if outage_from < moment < outage_to:
            moment += timedelta(seconds=sample)
            continue

        counter = shots_before(moment, start, cycle)
        delta, finding = shot_delta(previous_counter, counter)
        assert finding is None
        elapsed = (moment - previous_time).total_seconds()
        if elapsed >= SCENARIO["gapThresholdSec"]:
            gaps.append({"from": previous_time, "to": moment, "shots": delta})
        if is_count_spike(delta, elapsed, cycle, factor):
            spikes.append(moment)

        hour = moment.strftime("%H")
        buckets[hour] = buckets.get(hour, 0) + delta * cavity
        previous_time, previous_counter = moment, counter
        moment += timedelta(seconds=sample)
    return buckets, gaps, spikes


def hour_of(moment):
    return moment.replace(minute=0, second=0, microsecond=0)


def reallocation_candidate(gap):
    """C-03: 공백 증분을 시간대별 비율로 나눈 합계 0인 숏 보정 후보."""
    seconds_by_hour = {}
    cursor = gap["from"]
    while cursor < gap["to"]:
        slot_end = min(hour_of(cursor) + timedelta(hours=1), gap["to"])
        seconds_by_hour[hour_of(cursor)] = int((slot_end - cursor).total_seconds())
        cursor = slot_end

    total_seconds = sum(seconds_by_hour.values())
    allocation = {hour: gap["shots"] * sec // total_seconds for hour, sec in seconds_by_hour.items()}
    remainders = {hour: gap["shots"] * sec % total_seconds for hour, sec in seconds_by_hour.items()}
    leftover = gap["shots"] - sum(allocation.values())
    for hour in sorted(remainders, key=lambda item: (-remainders[item], item))[:leftover]:
        allocation[hour] += 1

    received_hour = hour_of(gap["to"])
    allocation[received_hour] = allocation.get(received_hour, 0) - gap["shots"]
    return {hour: shots for hour, shots in allocation.items() if shots}


class AvailableMinutesTest(unittest.TestCase):
    def test_dq05_start_inside_slot(self):
        self.assertEqual(available_minutes(at("08:00:00"), at("09:00:00"), at("08:03:00")), 57)
        self.assertEqual(available_minutes(at("09:00:00"), at("10:00:00"), at("09:08:00")), 52)

    def test_dq05_pause_and_end(self):
        minutes = available_minutes(at("09:00:00"), at("10:00:00"), at("08:00:00"), at("09:40:00"), 10)
        self.assertEqual(minutes, 30)

    def test_dq05_pause_longer_than_overlap_is_zero(self):
        minutes = available_minutes(at("09:00:00"), at("10:00:00"), at("09:50:00"), None, 20)
        self.assertEqual(minutes, 0)

    def test_dq05_not_started_with_pause_is_zero(self):
        self.assertEqual(available_minutes(at("08:00:00"), at("09:00:00"), at("10:00:00"), None, 10), 0)

    def test_dq05_not_started_is_zero(self):
        self.assertEqual(available_minutes(at("08:00:00"), at("09:00:00"), at("10:00:00")), 0)


class CounterTest(unittest.TestCase):
    def test_q02_normal_delta(self):
        self.assertEqual(shot_delta(100, 103), (3, None))

    def test_q03_reset_is_not_added_automatically(self):
        self.assertEqual(shot_delta(1240, 12), (0, "COUNTER_RESET"))

    def test_q04_rollover_within_allowed_shots(self):
        self.assertEqual(shot_delta(9999998, 2, counter_max=9999999, elapsed_sec=120), (4, None))

    def test_q04_rollover_boundary(self):
        self.assertEqual(shot_delta(9999998, 4, counter_max=9999999, elapsed_sec=120), (6, None))
        self.assertEqual(shot_delta(9999998, 5, counter_max=9999999, elapsed_sec=120), (0, "COUNTER_RESET"))

    def test_q04_large_drop_near_max_is_reset(self):
        self.assertEqual(shot_delta(9999998, 5000000, counter_max=9999999, elapsed_sec=120), (0, "COUNTER_RESET"))

    def test_q04_drop_far_from_max_is_reset(self):
        self.assertEqual(shot_delta(1240, 12, counter_max=9999999, elapsed_sec=120), (0, "COUNTER_RESET"))


class CountSpikeTest(unittest.TestCase):
    def test_dq03_one_shot_in_short_sample_is_normal(self):
        self.assertFalse(is_count_spike(1, 3, 30, 1.5))

    def test_dq03_backlog_explained_by_elapsed_time_is_not_spike(self):
        self.assertFalse(is_count_spike(60, 1800, 30, 1.5))

    def test_dq03_unexplained_jump_is_spike(self):
        self.assertTrue(is_count_spike(60, 3, 30, 1.5))


class ReferenceScenarioTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.buckets, cls.gaps, cls.spikes = run_scenario()
        cls.expected = SCENARIO["expected"]

    def test_raw_hour_buckets(self):
        self.assertEqual(self.buckets, self.expected["rawPiecesByHour"])
        self.assertEqual(sum(self.buckets.values()), self.expected["rawTotalPieces"])

    def test_findings(self):
        self.assertEqual(len(self.gaps), self.expected["dataGapCount"])
        self.assertEqual(len(self.spikes), self.expected["countSpikeCount"])

    def test_c03_reallocation_keeps_total(self):
        shots_by_hour = reallocation_candidate(self.gaps[0])
        shots = shots_by_hour[at("08:00:00")]
        pieces = shots * SCENARIO["activeCavityCount"]
        self.assertEqual(shots, self.expected["candidateShotsToPreviousHour"])
        self.assertEqual(pieces, self.expected["candidatePieces"])

        adjustments = {
            hour.strftime("%H"): qty * SCENARIO["activeCavityCount"] for hour, qty in shots_by_hour.items()
        }
        effective = {hour: qty + adjustments[hour] for hour, qty in self.buckets.items()}
        self.assertEqual(effective, self.expected["effectivePiecesByHour"])
        self.assertEqual(sum(effective.values()), self.expected["effectiveTotalPieces"])
        self.assertEqual(sum(adjustments.values()), 0)


class ReallocationTest(unittest.TestCase):
    def test_c03_gap_across_three_hours(self):
        gap = {"from": at("08:45:00"), "to": at("10:15:00"), "shots": 180}
        self.assertEqual(
            reallocation_candidate(gap),
            {at("08:00:00"): 30, at("09:00:00"): 120, at("10:00:00"): -150},
        )

    def test_c03_rounding_keeps_zero_sum(self):
        gap = {"from": at("08:59:00"), "to": at("10:01:00"), "shots": 61}
        adjustments = reallocation_candidate(gap)
        self.assertEqual(sum(adjustments.values()), 0)
        self.assertEqual(len(adjustments), 3)

    def test_c03_gap_ending_on_hour_boundary(self):
        gap = {"from": at("08:30:00"), "to": at("09:00:00"), "shots": 60}
        self.assertEqual(reallocation_candidate(gap), {at("08:00:00"): 60, at("09:00:00"): -60})

    def test_c03_gap_inside_one_hour_needs_no_adjustment(self):
        gap = {"from": at("08:10:00"), "to": at("08:40:00"), "shots": 60}
        self.assertEqual(reallocation_candidate(gap), {})


class AdjustmentTest(unittest.TestCase):
    def test_q08_slot_correction_is_a_delta_not_total_overwrite(self):
        raw_total, slot_before, slot_after = 828, 0, 53
        self.assertEqual(raw_total + (slot_after - slot_before), 881)


if __name__ == "__main__":
    unittest.main()

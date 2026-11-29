"""SQLite contract for the production SQLDelight claim query; no mobile build needed."""
import re
import sqlite3
import tempfile
import unittest
from pathlib import Path


class PartnerClaimSql(unittest.TestCase):
    def test_cold_claim_and_conflicts(self):
        src = next(p for p in Path(__file__).resolve().parents if p.name == 'src')
        text = next((src / 'commonMain/sqldelight').rglob('PhoenixDatabase.sq')).read_text()
        query = re.search(r'(?m)^partnerSetClaimState:\n([\s\S]*?;)', text)
        if query is None:
            self.fail('Missing partner-specific SQL claim gate')
        ddl = re.findall(r'(?m)^CREATE TABLE (?:IF NOT EXISTS )?(?:UserProfile|WorkoutSession|CompletedSet|WorkoutDeletion|MetricSample) \([\s\S]*?^\);', text)
        self.assertEqual(5, len(ddl))
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / 'workouts.db'
            db = sqlite3.connect(path)
            db.executescript('\n'.join(ddl))
            def state(owner, session, child):
                return db.execute(query[1], dict(profileId=owner, sessionId=session, setId=child)).fetchone()[0]
            try:
                self.assertEqual('BLOCKED', state('B', 's', 'k'))
                db.executemany('insert into UserProfile(id,name,createdAt) values(?,?,1)', [('A','A'), ('B','B')])
                self.assertEqual('NEW', state('B', 's', 'k'))
                db.execute("insert into WorkoutSession(id,timestamp,mode,targetReps,weightPerCableKg,profile_id,workout_completed_at_ms) values('s',1,'OldSchool',3,5,'B',2)")
                self.assertEqual('BLOCKED', state('B', 's', 'k'))
                db.execute("insert into CompletedSet(id,session_id,set_number,actual_reps,actual_weight_kg,completed_at) values('k','s',1,3,5,2)")
                db.commit()
                db.close()
                db = sqlite3.connect(path)
                self.assertEqual('EXISTING', state('B', 's', 'k'))
                self.assertEqual('BLOCKED', state('A', 's', 'k'))
                self.assertEqual('BLOCKED', state('B', 'other', 'k'))
                self.assertEqual('BLOCKED', state('B', 's', 'other'))
                db.execute("delete from UserProfile where id='B'")
                self.assertEqual('BLOCKED', state('B', 's', 'k'))
                db.execute("insert into WorkoutDeletion(mutation_id,profile_id,scope,portal_session_id,deleted_at,source) values('d','A','WORKOUT','removed',2,'LOCAL')")
                self.assertEqual('BLOCKED', state('A', 'removed', 'new-child'))
            finally:
                db.close()


if __name__ == '__main__':
    unittest.main()

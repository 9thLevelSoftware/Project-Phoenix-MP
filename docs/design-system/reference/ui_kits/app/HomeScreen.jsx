(() => {
const { ActionButton, CycleContextRow, WeekStrip, ActivityRow } = window.ProjectPhoenixDesignSystem_0fa12a;
const ACTIVITY = [
  { title: 'Pull Day A', detail: '12 sets • 96 total reps', timestamp: 'Dec 1 • 6:42 PM' },
  { title: 'Bench Press', detail: '3 sets • 24 total reps', timestamp: 'Nov 30 • 7:10 AM', exercise: true },
  { title: 'Push Day A', detail: '14 sets • 118 total reps', timestamp: 'Nov 29 • 6:15 PM' },
  { title: 'Workout Session', detail: '1 set • 1 total rep', timestamp: 'Nov 27 • 8:02 PM' },
];
function HomeScreen({ hasCycle, hasHistory, onNavigate }) {
  return (
    <div className="kit-home">
      <div className="kit-launch">
        {hasCycle && <ActionButton variant="primary" icon="play_arrow" iconAnimation="pulse" label="Start Workout" supportingText="Leg Day A" onClick={() => onNavigate('Workout')} />}
        <div className="kit-shortcuts">
          <div className="kit-pair">
            <ActionButton icon="fitness_center" iconOutlined label="Single Exercise" height={60} onClick={() => onNavigate('Single Exercise')} />
            <ActionButton icon="format_list_bulleted" label="Routines" height={60} onClick={() => onNavigate('Daily Routines')} />
          </div>
          <ActionButton icon="loop" iconAnimation="rotate" label="Cycles" height={60} onClick={() => onNavigate('Training Cycles')} />
        </div>
        <ActionButton variant="fire" icon="local_fire_department" label="Just Lift" onClick={() => onNavigate('Just Lift')} />
        {hasCycle && <CycleContextRow cycleName="Push / Pull / Legs" dayNumber={3} dayName="Legs" routineName="Leg Day A" onClick={() => onNavigate('Training Cycles')} />}
      </div>
      <WeekStrip active={hasHistory ? [0, 1] : []} today={2} streak={hasHistory ? 12 : 0} />
      <div>
        <h3 className="ph-section-title">Recent Activity</h3>
        {hasHistory
          ? <div className="kit-rows">{ACTIVITY.map(a => <ActivityRow key={a.title} title={a.title} detail={a.detail} timestamp={a.timestamp} onClick={a.exercise ? () => onNavigate('Single Exercise') : undefined} />)}</div>
          : <p className="ph-empty">No recent workouts yet.</p>}
      </div>
    </div>
  );
}
window.HomeScreen = HomeScreen;
})();

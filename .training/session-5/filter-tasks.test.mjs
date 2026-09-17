import test from 'node:test';
import assert from 'node:assert/strict';

import { filterTasks, loadTasks } from './filter-tasks.mjs';

const ids = (records) => records.map((record) => record.id);

test('непустой owner отбирает записи этого владельца', () => {
  const tasks = loadTasks();

  assert.deepEqual(ids(filterTasks(tasks, { owner: 'anna' })), ['T4', 'T1', 'T5']);
  assert.deepEqual(ids(filterTasks(tasks, { owner: 'boris' })), ['T2', 'T3']);
});

test('отсутствующий owner не ограничивает выборку', () => {
  const tasks = loadTasks();

  assert.deepEqual(ids(filterTasks(tasks, {})), ['T4', 'T2', 'T1', 'T5', 'T3']);
  assert.deepEqual(ids(filterTasks(tasks)), ['T4', 'T2', 'T1', 'T5', 'T3']);
});

test('пустой owner не ограничивает выборку', () => {
  const tasks = loadTasks();

  assert.deepEqual(ids(filterTasks(tasks, { owner: '' })), ['T4', 'T2', 'T1', 'T5', 'T3']);
});

test('неизвестный непустой owner не даёт совпадений', () => {
  const tasks = loadTasks();

  assert.deepEqual(filterTasks(tasks, { owner: 'nobody' }), []);
});

test('owner сравнивается точно, с учётом регистра и пробелов', () => {
  const tasks = loadTasks();

  assert.deepEqual(filterTasks(tasks, { owner: 'Anna' }), []);
  assert.deepEqual(filterTasks(tasks, { owner: ' anna ' }), []);
});

test('исходный порядок записей сохраняется', () => {
  const tasks = loadTasks();
  const selected = filterTasks(tasks, { owner: 'anna' });

  const positions = selected.map((record) => tasks.indexOf(record));
  assert.deepEqual(positions, [...positions].sort((a, b) => a - b));
  assert.deepEqual(ids(selected), ['T4', 'T1', 'T5']);
});

test('входной массив и содержимое записей не меняются', () => {
  const tasks = loadTasks();
  const untouched = loadTasks();

  const selected = filterTasks(tasks, { owner: 'anna' });

  assert.deepEqual(tasks, untouched);
  assert.deepEqual(selected, [
    { id: 'T4', owner: 'anna', status: 'open' },
    { id: 'T1', owner: 'anna', status: 'closed' },
    { id: 'T5', owner: 'anna', status: 'open' },
  ]);
});

test('пустой входной список даёт пустой результат', () => {
  assert.deepEqual(filterTasks([], { owner: 'anna' }), []);
  assert.deepEqual(filterTasks([]), []);
});

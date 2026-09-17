import { readFileSync } from 'node:fs';

// Путь к данным считается от расположения этого файла, а не от текущего каталога,
// поэтому загрузка работает и из корня репозитория, и из .training/session-5.
const TASKS_PATH = new URL('./tasks.json', import.meta.url);

/**
 * Читает учебный список задач.
 * Используется тестами; сама фильтрация работает с переданным списком.
 */
export function loadTasks() {
  return JSON.parse(readFileSync(TASKS_PATH, 'utf8'));
}

/**
 * Отбирает задачи по условиям фильтрации.
 *
 * Сейчас поддержан только фильтр owner:
 * отсутствующий или пустой owner не ограничивает выборку,
 * непустой сравнивается точно. Порядок и содержимое записей сохраняются.
 */
export function filterTasks(tasks, filters = {}) {
  const owner = filters.owner;
  const ownerIsSet = owner !== undefined && owner !== '';

  return tasks.filter((task) => !ownerIsSet || task.owner === owner);
}

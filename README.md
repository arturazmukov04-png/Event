# BloodBlade — ивент «Кровавый клинок» (Paper/Purpur 1.21.11, Java 21)

## Сборка .jar на GitHub
1. Создай репозиторий и загрузи в корень `pom.xml`, `src`, `README.md`.
2. Добавь `.github/workflows/build.yml` (если папка `.github` не загрузилась: Add file → Create new file, впиши этот путь и вставь содержимое).
3. Вкладка **Actions** → **Build plugin** → открой зелёный запуск → **Artifacts** → `BloodBlade`.
4. Распакуй, положи `.jar` в `plugins/` и перезапусти сервер.

## Использование
1. Один раз: возьми клинок в руку → `/bloodblade setreward`
2. `/bloodblade 100 70 -200 5m` (время: `90`, `90s`, `5m`)
3. Игроки: `/bloodblade join`, `/bloodblade leave`
4. `/bloodblade stop` — отмена, местность восстановится

Y — уровень, на котором стоят игроки (пол на блок ниже).
Если в зоне есть сундуки, таблички, рамки и т.п., ивент не запустится, чтобы ничего не пропало.
Настройки: `plugins/BloodBlade/config.yml`. PvP в мире должен быть включён.

# Доставка воды

Учебный проект по дисциплине «Введение в DevSecOps». Система ведёт подписчиков и заказы питьевой воды, а события создания заказа записывает в журнал уведомлений.

## Запуск

Нужны Docker с Compose v2, Bash, curl и Python 3. Из корня репозитория в Ubuntu или WSL:

```bash
./scripts/init-env.sh
docker compose up --build -d --wait --scale water-orders=2
docker compose ps
curl -fsS http://127.0.0.1:8080/health
CHECK_REPLICAS=1 CHECK_PERSISTENCE=1 REPLICAS=2 ./scripts/check.sh
```

Скрипт создаёт временного учебного подписчика и заказ, проверяет их и удаляет. Проверка сохранения данных кратковременно перезапускает весь учебный стек. Том PostgreSQL при этом сохраняется. Обычная остановка — `docker compose down`.

## API

| Метод | URL | Действие |
| --- | --- | --- |
| GET | `/health` | Проверка точки входа |
| GET, POST | `/api/subscribers` | Список и создание подписчиков |
| GET, PUT, DELETE | `/api/subscribers/{id}` | Чтение, изменение и удаление |
| GET, POST | `/api/water-orders` | Кэшируемый список и создание заказа |
| GET, PUT, DELETE | `/api/water-orders/{id}` | Чтение, изменение и удаление |
| POST | `/api/notifications` | Приём тестового сообщения с идентификаторами |

Для подписчика передайте `fullName` и `phone`. Для заказа — `subscriberId`, `address`, `bottleSize`, `bottles` и `delivered`. Используйте вымышленные значения для демонстрации.

## Реестр образов

После входа в Docker Hub выполните `DOCKERHUB_USER=ваш_логин ./scripts/publish-images.sh`. Добавьте имя пространства в переменную `DOCKERHUB_USER` файла .env. Запуск из реестра:

```bash
docker compose -f docker-compose.yml -f docker-compose.registry.yml pull
docker compose -f docker-compose.yml -f docker-compose.registry.yml up --no-build -d --wait
```

Для публикации через GitHub Actions предусмотрен ручной процесс **Publish Docker Hub images**. Он принимает имя пользователя Docker Hub, использует секрет репозитория `DOCKERHUB_TOKEN` и проверяет, что стек запускается из опубликованных образов. Токен хранится только в настройках секретов GitHub.

## Архитектура и портфолио

- [Модель C4 и путь запроса](docs/architecture.md)
- [Чек-лист безопасности](docs/security.md)
- Паспорт проекта [DOCX](portfolio/passport.docx) и [PDF](portfolio/passport.pdf)
- Презентация для защиты [PPTX](portfolio/defense.pptx) и [PDF](portfolio/defense.pdf)
- [Отчёт о проверке](portfolio/verification.pdf)
- [Успешная интеграционная проверка](https://github.com/mustafaevr8333-collab/water-system/actions/runs/48553545328)

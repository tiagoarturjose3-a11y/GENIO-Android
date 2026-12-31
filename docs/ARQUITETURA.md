# Arquitetura técnica do GENIO

## Componentes

### 1. Aplicação Android
- Kotlin e Jetpack Compose.
- Interface de conversa e painel de controlo.
- Captura de áudio apenas após ação/permissão adequada.
- Integração com funcionalidades Android através de APIs e intents oficiais.
- Armazenamento local protegido para preferências e dados que não precisem de sincronização.

### 2. Backend seguro
- Ponto de entrada autenticado para pedidos da aplicação.
- Segredos e chaves de fornecedor guardados em variáveis de ambiente ou gestor de segredos.
- Validação de pedidos, limites de tamanho, quotas, rate limiting e registo mínimo de eventos.
- Autorização por utilizador antes de aceder a memória ou executar ferramentas.
- Nunca confiar numa chave estática embutida no APK como autenticação suficiente: aplicações móveis podem ser inspecionadas.

### 3. Camada de inteligência
- OpenAI Responses API para pedidos multimodais, raciocínio e chamadas de ferramentas.
- Modelo escolhido por configuração do servidor, permitindo trocar de modelo sem atualizar a aplicação.
- Instruções de sistema versionadas e testes de qualidade.
- Contexto e memória enviados apenas quando necessários e permitidos.

### 4. Voz
- Reconhecimento de fala e síntese de voz.
- Realtime API pode ser avaliada para conversas de baixa latência.
- Controlos visíveis de microfone, estado de gravação e interrupção.

### 5. Memória e dados
- Separar memória de perfil, preferências e histórico de conversas.
- Consentimento e controlos de consulta, correção e eliminação.
- Minimização de dados, encriptação em trânsito e em repouso.
- Política de retenção documentada.

## Fluxo de um pedido
1. Utilizador escreve ou fala.
2. Aplicação prepara o pedido e envia-o ao backend autenticado.
3. Backend valida identidade, limites e permissões.
4. Backend chama a camada de IA com contexto autorizado.
5. Se houver uma chamada de ferramenta, o backend valida a ação e pede confirmação quando necessário.
6. Aplicação apresenta a resposta ou o resultado da ação.

## Segurança obrigatória
- Nunca guardar OPENAI_API_KEY no código Android, no APK, no GitHub ou em ficheiros públicos.
- Nunca colocar tokens de produção em logs.
- Usar HTTPS.
- Aplicar quotas e limites de custo por utilizador.
- Exigir confirmação para ações externas ou irreversíveis.
- Manter dependências atualizadas e testar falhas de rede e autenticação.

## Decisões ainda por tomar
- Provedor de alojamento do backend.
- Estratégia de autenticação dos utilizadores.
- Base de dados e sincronização da memória.
- Serviço de voz e política de ativação.
- Orçamento mensal e limites de utilização da API.

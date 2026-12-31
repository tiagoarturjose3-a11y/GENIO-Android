# GENIO — Assistente Pessoal Android

O GENIO é um projeto de assistente pessoal para Android. O objetivo é reunir conversa por texto e voz, inteligência artificial, memória autorizada e ferramentas úteis do telemóvel, sempre com permissões claras.

## Estado atual

**Versão inicial: 0.1.0**

- Estrutura nativa Android com Kotlin e Jetpack Compose.
- Primeiro ecrã de conversa.
- Envio e apresentação local de mensagens para testar a interface.
- Workflow do GitHub Actions para compilar automaticamente um APK de teste.

## O que ainda não está ligado

- Serviço de inteligência artificial.
- Reconhecimento e resposta por voz.
- Memória persistente.
- Abertura de aplicações e automação de tarefas.
- Lembretes e agenda.

Estas funções serão implementadas por etapas. Não coloques chaves de API, palavras-passe ou outros segredos diretamente no código ou no repositório.

## Gerar o APK

Cada atualização na branch `main` inicia a compilação em **Actions**. Também podes iniciar uma compilação manualmente em:

**Actions → Build GENIO Android APK → Run workflow**

Quando terminar, abre a execução e descarrega o artefacto **GENIO-debug-APK**.

## Requisitos

- Android 8.0 (API 26) ou superior.
- A versão de teste é um APK debug; ainda não é uma versão pronta para publicação na Play Store.
